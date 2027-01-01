package io.github.zopulus.coogle.migration

import android.content.ComponentName
import android.content.Context
import android.os.UserHandle
import android.os.Binder
import io.github.zopulus.coogle.PrivilegedPackages
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Resources
import io.github.libxposed.api.XposedInterface
import io.github.zopulus.coogle.FeatureConfig
import io.github.zopulus.coogle.FeaturePolicy
import io.github.zopulus.coogle.migration.AssistantFeatureHooks.SYSTEM_SERVER_PM_CLASSES
import io.github.zopulus.coogle.migration.AssistantRuntime.findSystemContext
import io.github.zopulus.coogle.migration.AssistantRuntime.installedHooks
import io.github.zopulus.coogle.migration.AssistantRuntime.log
import io.github.zopulus.coogle.migration.AssistantRuntime.markClassHooked
import io.github.zopulus.coogle.migration.AssistantRuntime.systemContext
import io.github.zopulus.coogle.migration.AssistantRuntime.unmarkClassHooked
import io.github.zopulus.coogle.migration.AssistantSystemUiHooks.withExpRegion
import io.github.zopulus.coogle.migration.compat.ModernHookBridge as XposedBridge
import io.github.zopulus.coogle.migration.compat.ModernReflect as XposedHelpers
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

internal object LiveCaptionHooks {
    const val ASI_PACKAGE = "com.google.android.as"
    private const val ASI_CAPTIONS_SERVICE =
        "com.google.android.as/com.google.android.apps.miphone.aiai.captions.SystemCaptionsManagerService"
    private const val CAPTIONS_TILE_SUFFIX = "CaptionsTileService"
    private const val ROLE_SYSTEM_AUDIO_INTELLIGENCE = "android.app.role.SYSTEM_AUDIO_INTELLIGENCE"
    private const val SERVICE_FLAGS = PackageManager.MATCH_DIRECT_BOOT_AWARE or PackageManager.MATCH_DIRECT_BOOT_UNAWARE
    private val captionsService by lazy { ComponentName.unflattenFromString(ASI_CAPTIONS_SERVICE) }
    private val isPrivilegedApp by lazy { ApplicationInfo::class.java.getMethod("isPrivilegedApp") }

    private val roleTargets = ConcurrentHashMap.newKeySet<Class<*>>()
    private val roleAttempts = ConcurrentHashMap<Int, Int>()
    private val checkingPackages = ThreadLocal<Boolean>()

    private val captionsServiceConfigResId: Int by lazy {
        runCatching {
            Class.forName("com.android.internal.R\$string")
                .getField("config_defaultSystemCaptionsManagerService")
                .getInt(null)
        }.getOrElse {
            Resources.getSystem().getIdentifier(
                "config_defaultSystemCaptionsManagerService",
                "string",
                "android",
            )
        }
    }

    fun hookSystemServer(classLoader: ClassLoader) {
        val resId = captionsServiceConfigResId
        if (resId != 0) {
            hookSystemCaptionsStartup(classLoader, resId)
            hookSystemCaptionsNameResolver(classLoader, resId)
            hookSystemCaptionsPackageLookup(classLoader, resId)
        }
        if (!installRoleHooks(classLoader)) {
            hookRoleServiceLoader(classLoader)
        }
    }

    fun hookSystemUi(classLoader: ClassLoader) {
        hookVolumeControllerCaptionsGate(classLoader)
        hookVolumeDialogCaptionsGate(classLoader)
        hookQsTileCaptionsSuppression(classLoader)
    }

    private fun hookSystemCaptionsStartup(classLoader: ClassLoader, resId: Int) {
        val cls = XposedHelpers.findClassIfExists("com.android.server.SystemServer", classLoader) ?: return
        val group = "system:captions-startup"
        if (!markClassHooked(cls, group)) return
        runCatching {
            val methods = cls.declaredMethods.filter { method ->
                method.name == "deviceHasConfigString" &&
                    method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterCount == 2 &&
                    method.parameterTypes[1] == Int::class.javaPrimitiveType
            }
            check(methods.isNotEmpty()) { "SystemServer#deviceHasConfigString not found" }
            XposedBridge.atomic {
                methods.forEach { method ->
                    XposedBridge.hookInterceptor(method) { chain ->
                        if (chain.getArg(1) == resId && serviceReady(0)) true
                        else chain.proceed()
                    }
                }
            }
        }.onFailure {
            unmarkClassHooked(cls, group)
            log("Failed to hook SystemServer#deviceHasConfigString for Live Caption", it)
        }
    }

    private fun hookSystemCaptionsNameResolver(classLoader: ClassLoader, resId: Int) {
        val cls = XposedHelpers.findClassIfExists(
            "com.android.server.infra.FrameworkResourcesServiceNameResolver",
            classLoader,
        ) ?: return
        val group = "system:captions-name-resolver"
        if (!markClassHooked(cls, group)) return
        runCatching {
            val resField = XposedHelpers.findField(cls, "mStringResourceId").apply {
                require(type == Int::class.javaPrimitiveType)
            }
            val methods = cls.declaredMethods.filter { method ->
                method.name == "readServiceName" &&
                    method.returnType == String::class.java &&
                    method.parameterCount == 1 &&
                    method.parameterTypes[0] == Int::class.javaPrimitiveType
            }
            check(methods.isNotEmpty()) { "FrameworkResourcesServiceNameResolver#readServiceName not found" }
            XposedBridge.atomic {
                methods.forEach { method ->
                    XposedBridge.hookInterceptor(method) { chain ->
                        val instance = chain.thisObject
                        if (instance != null && resField.getInt(instance) == resId && serviceReady(chain.getArg(0) as Int)) {
                            ASI_CAPTIONS_SERVICE
                        } else {
                            chain.proceed()
                        }
                    }
                }
            }
        }.onFailure {
            unmarkClassHooked(cls, group)
            log("Failed to hook FrameworkResourcesServiceNameResolver for Live Caption", it)
        }
    }

    private fun hookSystemCaptionsPackageLookup(classLoader: ClassLoader, resId: Int) {
        SYSTEM_SERVER_PM_CLASSES.forEach { className ->
            val cls = XposedHelpers.findClassIfExists(className, classLoader)
                ?: XposedHelpers.findClassIfExists(className, ClassLoader.getSystemClassLoader())
                ?: return@forEach
            val group = "system:captions-package-lookup"
            if (!markClassHooked(cls, group)) return@forEach
            val byResMethods = cls.declaredMethods.filter { method ->
                method.name == "getPackageFromComponentString" &&
                    !Modifier.isAbstract(method.modifiers) &&
                    method.returnType == String::class.java &&
                    method.parameterCount == 1 &&
                    method.parameterTypes[0] == Int::class.javaPrimitiveType
            }
            val directMethods = cls.declaredMethods.filter { method ->
                method.name == "getSystemCaptionsServicePackageName" &&
                    !Modifier.isAbstract(method.modifiers) &&
                    method.returnType == String::class.java &&
                    method.parameterCount == 0
            }
            if (byResMethods.isEmpty() && directMethods.isEmpty()) {
                unmarkClassHooked(cls, group)
                return@forEach
            }
            runCatching {
                XposedBridge.atomic {
                    byResMethods.forEach { method ->
                        XposedBridge.hookInterceptor(method) { chain ->
                            if (chain.getArg(0) == resId && serviceReady(0)) ASI_PACKAGE
                            else chain.proceed()
                        }
                    }
                    directMethods.forEach { method ->
                        XposedBridge.hookInterceptor(method) { chain ->
                            val original = chain.proceed() as? String
                            if (!original.isNullOrEmpty() || !liveCaptionActive()) original
                            else if (serviceReady(0)) ASI_PACKAGE else original
                        }
                    }
                }
            }.onFailure {
                unmarkClassHooked(cls, group)
                log("Failed to hook Live Caption package lookup in $className", it)
            }
        }
    }

    private fun hookRoleServiceLoader(classLoader: ClassLoader) {
        val managerClass = XposedHelpers.findClassIfExists(
            "com.android.server.SystemServiceManager",
            classLoader,
        ) ?: return
        val key = "system:role-service-loader"
        if (!installedHooks.add(key)) return
        runCatching {
            val methods = managerClass.declaredMethods.filter { method ->
                method.name == "startService" &&
                    method.parameterCount == 1 &&
                    method.parameterTypes[0].name == "com.android.server.SystemService"
            }
            check(methods.isNotEmpty()) { "SystemServiceManager#startService(SystemService) not found" }
            val handles = CopyOnWriteArrayList<XposedInterface.HookHandle>()
            XposedBridge.atomic {
                methods.forEach { method ->
                    handles += XposedBridge.hookInterceptor(method) { chain ->
                        val service = chain.getArg(0)
                        if (service?.javaClass?.name == "com.android.role.RoleService" &&
                            service.javaClass.classLoader?.let(::installRoleHooks) == true) {
                            handles.forEach { handle -> runCatching { handle.unhook() } }
                            handles.clear()
                        }
                        chain.proceed()
                    }
                }
            }
        }.onFailure {
            installedHooks.remove(key)
            log("Failed to hook SystemServiceManager for RoleService", it)
        }
    }

    private fun installRoleHooks(classLoader: ClassLoader): Boolean {
        val roleCls = XposedHelpers.findClassIfExists("com.android.role.controller.model.Role", classLoader)
        if (roleCls != null && markClassHooked(roleCls, "system:captions-role-default-holders")) {
            runCatching {
                val getNameMethod = roleCls.getDeclaredMethod("getName").apply {
                    require(returnType == String::class.java)
                    isAccessible = true
                }
                val methods = roleCls.declaredMethods.filter { method ->
                    method.name == "getDefaultHoldersAsUser" &&
                        List::class.java.isAssignableFrom(method.returnType) &&
                        method.parameterCount == 2
                }
                check(methods.isNotEmpty()) { "Role#getDefaultHoldersAsUser not found" }
                XposedBridge.atomic {
                    methods.forEach { method ->
                        XposedBridge.hookInterceptor(method) { chain ->
                            val role = chain.thisObject
                            if (!liveCaptionActive() || role == null ||
                                getNameMethod.invoke(role) != ROLE_SYSTEM_AUDIO_INTELLIGENCE
                            ) return@hookInterceptor chain.proceed()
                            val user = chain.args.filterIsInstance<UserHandle>().firstOrNull()
                            val id = AssistantRuntime.extractUserId(user)
                                ?: chain.args.filterIsInstance<Int>().firstOrNull()
                                ?: return@hookInterceptor chain.proceed()
                            if (serviceReady(id)) listOf(ASI_PACKAGE) else chain.proceed()
                        }
                    }
                }
                roleTargets.add(roleCls)
            }.onFailure {
                unmarkClassHooked(roleCls, "system:captions-role-default-holders")
                log("Failed to hook Role#getDefaultHoldersAsUser for Live Caption", it)
            }
        }

        val stateCls = XposedHelpers.findClassIfExists("com.android.role.RoleUserState", classLoader)
        if (stateCls != null && markClassHooked(stateCls, "system:captions-role-user-state")) {
            runCatching {
                val userIdField = XposedHelpers.findField(stateCls, "mUserId").apply {
                    require(type == Int::class.javaPrimitiveType)
                }
                val getRoleHoldersMethod = stateCls.getDeclaredMethod("getRoleHolders", String::class.java).apply {
                    isAccessible = true
                }
                val getPackagesHashMethod = stateCls.getDeclaredMethod("getPackagesHash").apply {
                    require(returnType == String::class.java)
                    isAccessible = true
                }
                XposedBridge.hookInterceptor(getPackagesHashMethod) { chain ->
                    val hash = chain.proceed() as? String ?: return@hookInterceptor null
                    val state = chain.thisObject ?: return@hookInterceptor hash
                    val holders = runCatching {
                        getRoleHoldersMethod.invoke(state, ROLE_SYSTEM_AUDIO_INTELLIGENCE) as? Set<*>
                    }.getOrNull() ?: return@hookInterceptor hash
                    val userId = userIdField.getInt(state)
                    val wantRole = if (liveCaptionActive()) {
                        packageState(userId) ?: return@hookInterceptor hash
                    } else false
                    if (holders.contains(ASI_PACKAGE) == wantRole) {
                        roleAttempts.remove(userId)
                        return@hookInterceptor hash
                    }
                    // Retry only on the platform's own checks, never schedule a polling loop.
                    val attempt = roleAttempts.compute(userId) { _, previous ->
                        val count = previous?.takeIf { (it > 0) == wantRole } ?: 0
                        (count + if (wantRole) 1 else -1).coerceIn(-4, 4)
                    } ?: return@hookInterceptor hash
                    if (kotlin.math.abs(attempt) <= 3) null else hash
                }
                roleTargets.add(stateCls)
            }.onFailure {
                unmarkClassHooked(stateCls, "system:captions-role-user-state")
                log("Failed to hook RoleUserState#getPackagesHash for Live Caption", it)
            }
        }
        // Both targets must be reachable through this loader, not two unrelated ones.
        return roleCls != null && stateCls != null && roleCls in roleTargets && stateCls in roleTargets
    }

    private fun hookVolumeControllerCaptionsGate(classLoader: ClassLoader) {
        val cls = XposedHelpers.findClassIfExists(
            "com.oplus.systemui.volume.eximpl.OplusVolumeControllerExImpl",
            classLoader,
        ) ?: return
        val group = "systemui:volume-controller-captions-gate"
        if (!markClassHooked(cls, group)) return
        runCatching {
            val methods = cls.declaredMethods.filter { it.name == "onGetCaptionsComponentStateW" }
            check(methods.isNotEmpty()) { "OplusVolumeControllerExImpl#onGetCaptionsComponentStateW not found" }
            XposedBridge.atomic {
                methods.forEach { method ->
                    XposedBridge.hookInterceptor(method) { chain ->
                        withExpRegion(liveCaptionActive()) { chain.proceed() }
                    }
                }
            }
        }.onFailure {
            unmarkClassHooked(cls, group)
            log("Failed to hook OplusVolumeControllerExImpl for Live Caption", it)
        }
    }

    private fun hookVolumeDialogCaptionsGate(classLoader: ClassLoader) {
        val cls = XposedHelpers.findClassIfExists(
            "com.oplus.systemui.volume.view.OplusVolumeDialogView",
            classLoader,
        ) ?: return
        val group = "systemui:volume-dialog-captions-gate"
        if (!markClassHooked(cls, group)) return
        runCatching {
            val targetNames = setOf(
                "initDialog",
                "initODICaptionsH",
                "initODICaptionsAnimation",
                "showSliderVolume",
            )
            val methods = cls.declaredMethods.filter { it.name in targetNames }
            check(methods.any { it.name == "initDialog" }) { "OplusVolumeDialogView#initDialog not found" }
            XposedBridge.atomic {
                methods.forEach { method ->
                    XposedBridge.hookInterceptor(method) { chain ->
                        withExpRegion(liveCaptionActive()) { chain.proceed() }
                    }
                }
            }
        }.onFailure {
            unmarkClassHooked(cls, group)
            log("Failed to hook OplusVolumeDialogView for Live Caption", it)
        }
    }

    private fun hookQsTileCaptionsSuppression(classLoader: ClassLoader) {
        hookQsHostCaptionsFilter(classLoader)
        hookQsSpecCaptionsFilter(classLoader)
        hookCustomTileCaptionsAvailability(classLoader)
        hookInstalledTilesCaptionsRepository(classLoader)
        for (name in listOf(
            "com.android.systemui.qs.customize.TileQueryHelper",
            "com.oplus.systemui.qs.customize.OplusTileQueryHelper",
            "com.oplus.systemui.qs.customize.OplusSepQueryTileHelper",
        )) hookTileEditor(classLoader, name)
    }

    private fun hookTileEditor(loader: ClassLoader, name: String) {
        val cls = XposedHelpers.findClassIfExists(name, loader) ?: return
        val group = "systemui:caption-editor"
        if (!markClassHooked(cls, group)) return
        runCatching {
            val methods = cls.declaredMethods.filter {
                it.name == "addTile" && it.returnType == Void.TYPE &&
                    it.parameterTypes.firstOrNull() == String::class.java
            }
            check(methods.isNotEmpty()) { "addTile(String, …) missing" }
            XposedBridge.atomic {
                methods.forEach { method ->
                    XposedBridge.hookInterceptor(method) { chain ->
                        if (!liveCaptionActive() && isLiveCaptionTileSpec(chain.getArg(0) as? String)) null
                        else chain.proceed()
                    }
                }
            }
        }.onFailure {
            unmarkClassHooked(cls, group)
            log("Failed to filter Live Caption in $name", it)
        }
    }

    private fun hookQsHostCaptionsFilter(classLoader: ClassLoader) {
        val cls = XposedHelpers.findClassIfExists(
            "com.oplus.systemui.qs.helper.QSTileHostHelper",
            classLoader,
        ) ?: return
        val group = "systemui:qs-host-captions-filter"
        if (!markClassHooked(cls, group)) return
        runCatching {
            val methods = cls.declaredMethods.filter { method ->
                method.name == "isComponentAvailable" &&
                    method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterCount == 2 &&
                    method.parameterTypes[1] == ComponentName::class.java
            }
            check(methods.isNotEmpty()) { "QSTileHostHelper#isComponentAvailable not found" }
            XposedBridge.atomic {
                methods.forEach { method ->
                    XposedBridge.hookInterceptor(method) { chain ->
                        val component = chain.getArg(1) as? ComponentName
                        if (!liveCaptionActive() && isLiveCaptionTileComponent(component)) false
                        else chain.proceed()
                    }
                }
            }
        }.onFailure {
            unmarkClassHooked(cls, group)
            log("Failed to hook QSTileHostHelper for Live Caption tile suppression", it)
        }
    }

    private fun hookQsSpecCaptionsFilter(classLoader: ClassLoader) {
        val cls = XposedHelpers.findClassIfExists(
            "com.oplus.systemui.qs.helper.QSTileFilterHelper",
            classLoader,
        ) ?: return
        val group = "systemui:qs-spec-captions-filter"
        if (!markClassHooked(cls, group)) return
        runCatching {
            val methods = cls.declaredMethods.filter { method ->
                method.name == "filterRemoveSpecs" &&
                    method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterCount == 2 &&
                    method.parameterTypes[1] == String::class.java
            }
            check(methods.isNotEmpty()) { "QSTileFilterHelper#filterRemoveSpecs not found" }
            XposedBridge.atomic {
                methods.forEach { method ->
                    XposedBridge.hookInterceptor(method) { chain ->
                        val spec = chain.getArg(1) as? String
                        if (!liveCaptionActive() && isLiveCaptionTileSpec(spec)) true
                        else chain.proceed()
                    }
                }
            }
        }.onFailure {
            unmarkClassHooked(cls, group)
            log("Failed to hook QSTileFilterHelper for Live Caption tile suppression", it)
        }
    }

    private fun hookCustomTileCaptionsAvailability(classLoader: ClassLoader) {
        val cls = XposedHelpers.findClassIfExists(
            "com.android.systemui.qs.external.CustomTile",
            classLoader,
        ) ?: return
        val group = "systemui:custom-tile-captions-filter"
        if (!markClassHooked(cls, group)) return
        runCatching {
            val componentField = XposedHelpers.findField(cls, "mComponent").apply {
                require(ComponentName::class.java.isAssignableFrom(type))
            }
            val methods = cls.declaredMethods.filter { method ->
                method.name == "isAvailable" &&
                    method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterCount == 0
            }
            check(methods.isNotEmpty()) { "CustomTile#isAvailable not found" }
            XposedBridge.atomic {
                methods.forEach { method ->
                    XposedBridge.hookInterceptor(method) { chain ->
                        val tile = chain.thisObject
                        val component = tile?.let { componentField.get(it) as? ComponentName }
                        if (!liveCaptionActive() && isLiveCaptionTileComponent(component)) false
                        else chain.proceed()
                    }
                }
            }
        }.onFailure {
            unmarkClassHooked(cls, group)
            log("Failed to hook CustomTile#isAvailable for Live Caption tile suppression", it)
        }
    }

    private fun hookInstalledTilesCaptionsRepository(classLoader: ClassLoader) {
        val cls = XposedHelpers.findClassIfExists(
            "com.android.systemui.qs.pipeline.data.repository.InstalledTilesComponentRepositoryImpl",
            classLoader,
        ) ?: return
        val group = "systemui:installed-tiles-captions-filter"
        if (!markClassHooked(cls, group)) return
        runCatching {
            val methods = cls.declaredMethods.filter { method ->
                method.returnType == List::class.java && when (method.name) {
                    "access\$reloadComponents" -> method.parameterTypes.contentEquals(
                        arrayOf(cls, Integer.TYPE, android.content.pm.PackageManager::class.java))
                    "reloadComponents", "getInstalledTilesServiceInfos" ->
                        Integer.TYPE in method.parameterTypes
                    else -> false
                }
            }
            check(methods.isNotEmpty()) { "InstalledTilesComponentRepositoryImpl query methods not found" }
            XposedBridge.atomic {
                methods.forEach { method ->
                    XposedBridge.hookInterceptor(method) { chain ->
                        val original = chain.proceed() as? List<*> ?: return@hookInterceptor null
                        if (liveCaptionActive()) original
                        else filterOutLiveCaptionServices(original)
                    }
                }
            }
        }.onFailure {
            unmarkClassHooked(cls, group)
            log("Failed to hook InstalledTilesComponentRepositoryImpl for Live Caption tile suppression", it)
        }
    }

    private fun filterOutLiveCaptionServices(services: List<*>): List<*> {
        if (services.none(::isCaptionEntry)) return services
        return services.filterNot(::isCaptionEntry)
    }

    private fun isCaptionEntry(entry: Any?): Boolean = when (entry) {
        is ComponentName -> isLiveCaptionTileComponent(entry)
        is ServiceInfo -> isLiveCaptionTileService(entry)
        is android.content.pm.ResolveInfo -> isLiveCaptionTileService(entry.serviceInfo)
        else -> false
    }

    private fun isLiveCaptionTileComponent(component: ComponentName?): Boolean =
        component != null &&
            component.packageName == ASI_PACKAGE &&
            component.className.endsWith(CAPTIONS_TILE_SUFFIX)

    private fun isLiveCaptionTileService(serviceInfo: ServiceInfo?): Boolean =
        serviceInfo != null &&
            serviceInfo.packageName == ASI_PACKAGE &&
            serviceInfo.name?.endsWith(CAPTIONS_TILE_SUFFIX) == true

    private fun isLiveCaptionTileSpec(spec: String?): Boolean {
        if (spec.isNullOrEmpty()) return false
        val normalized = spec.trim()
        return (normalized.startsWith("custom($ASI_PACKAGE/") &&
            normalized.endsWith("$CAPTIONS_TILE_SUFFIX)")) ||
            (normalized.startsWith("$ASI_PACKAGE/") &&
                normalized.endsWith(CAPTIONS_TILE_SUFFIX))
    }

    private fun liveCaptionActive(): Boolean = FeatureConfig.enabled(FeaturePolicy.LIVE_CAPTION)

    private fun serviceReady(userId: Int) = liveCaptionActive() && packageState(userId) == true

    private fun trustedSystemApp(pm: PackageManager, app: ApplicationInfo?, name: String): Boolean =
        app != null && app.packageName == name && app.enabled &&
            app.flags and ApplicationInfo.FLAG_SYSTEM != 0 && isPrivilegedApp.invoke(app) == true &&
            PrivilegedPackages.trusted(pm, name)

    // Unknown during early boot must neither grant privileges nor consume a retry.
    private fun packageState(userId: Int): Boolean? {
        if (userId < 0 || checkingPackages.get() == true) return null
        val system = systemContext ?: findSystemContext() ?: return null
        checkingPackages.set(true)
        val token = Binder.clearCallingIdentity()
        return try {
            val context = if (userId == 0) system else {
                val handle = UserHandle::class.java.getMethod("of", Integer.TYPE).invoke(null, userId)
                Context::class.java.getMethod("createContextAsUser", UserHandle::class.java, Integer.TYPE)
                    .invoke(system, handle, 0) as Context
            }
            val pm = context.packageManager
            // Reuse the ASI application info from this lookup, even before first unlock.
            val service = pm.getServiceInfo(captionsService ?: return false, SERVICE_FLAGS)
            service.enabled && trustedSystemApp(pm, service.applicationInfo, ASI_PACKAGE) &&
                trustedSystemApp(pm, pm.getApplicationInfo(PrivilegedPackages.PCS, 0), PrivilegedPackages.PCS)
        } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
            false
        } catch (_: Exception) {
            null
        } finally {
            Binder.restoreCallingIdentity(token)
            checkingPackages.remove()
        }
    }
}
