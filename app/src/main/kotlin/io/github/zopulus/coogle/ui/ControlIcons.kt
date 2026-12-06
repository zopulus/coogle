// Lucide rotate-cw, ISC; see assets/lucide-icons-LICENSE.txt.
// Material icons, Apache-2.0; see META-INF/licenses/Apache-2.0.txt.
package io.github.zopulus.coogle.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

internal object ControlIcons {
    private fun material(name: String, vararg paths: String, autoMirror: Boolean = false): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = autoMirror).apply {
            for (spec in paths) addPath(addPathNodes(spec), fill = SolidColor(Color.Black))
        }.build()

    // Fixed ColorOS Settings magic_cube_ic artwork; Icon supplies Coogle's theme tint.
    val ActionButton: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        ImageVector.Builder("ActionButton", 24.dp, 24.dp, 24f, 24f).apply {
            addPath(addPathNodes("M15.299,5.305H22V21.351C22,21.709 21.737,22 21.414,22H15.299V5.305Z"),
                fill = SolidColor(Color.Black), fillAlpha = 0.4f)
            addPath(addPathNodes("M14,22H12.7C12.313,22 12,21.687 12,21.3V4.8C12,3.253 13.253,2 14.8,2H21.3C21.687,2 22,2.313 22,2.7V4H14.8C14.358,4 14,4.358 14,4.8V22Z"),
                fill = SolidColor(Color.Black))
            addPath(addPathNodes("M10,9V13"), stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round)
            addPath(addPathNodes("M7.689,10.283L3.818,7.041C3.427,6.713 2.903,7.133 3.015,7.689C3.153,8.372 3.266,9.162 3.316,10.042H0.957C0.428,10.042 0,10.47 0,10.999C0,11.527 0.428,11.956 0.957,11.956H3.313C3.275,12.632 3.194,13.42 3.017,14.302C2.905,14.857 3.427,15.284 3.817,14.957C5.108,13.877 6.398,12.796 7.689,11.715C8.104,11.368 8.104,10.63 7.689,10.283Z"),
                fill = SolidColor(Color.Black))
        }.build()
    }

    val Restart: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        ImageVector.Builder("Restart", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(21f, 12f)
                arcToRelative(9f, 9f, 0f, true, true, -9f, -9f)
                curveToRelative(2.52f, 0f, 4.93f, 1f, 6.74f, 2.74f)
                lineTo(21f, 8f)
                moveTo(21f, 3f)
                verticalLineToRelative(5f)
                horizontalLineToRelative(-5f)
            }
        }.build()
    }

    val HomeFilled: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Filled.Home", "M10,20 v-6 h4 v6 h5 v-8 h3 L12,3 L2,12 h3 v8 Z")
    }
    val HomeOutlined: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Outlined.Home",
            "M12,5.69 l5,4.5 V18 h-2 v-6 H9 v6 H7 v-7.81 l5,-4.5 M12,3 L2,12 h3 v8 h6 v-6 h2 v6 h6 v-8 h3 L12,3 Z")
    }
    val FeaturesFilled: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Filled.GridView",
            "M3,3 v8 h8 V3 H3 Z M13,3 v8 h8 V3 H13 Z M3,13 v8 h8 v-8 H3 Z M13,13 v8 h8 v-8 H13 Z")
    }
    val FeaturesOutlined: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Outlined.GridView",
            "M3,3 v8 h8 V3 H3 Z M9,9 H5 V5 h4 V9 Z M3,13 v8 h8 v-8 H3 Z M9,19 H5 v-4 h4 V19 Z M13,3 v8 h8 V3 H13 Z M19,9 h-4 V5 h4 V9 Z M13,13 v8 h8 v-8 H13 Z M19,19 h-4 v-4 h4 V19 Z")
    }
    val SettingsFilled: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Filled.Settings",
            "M19.14,12.94 c0.04,-0.3,0.06,-0.61,0.06,-0.94 c0,-0.32,-0.02,-0.64,-0.07,-0.94 l2.03,-1.58 c0.18,-0.14,0.23,-0.41,0.12,-0.61 l-1.92,-3.32 c-0.12,-0.22,-0.37,-0.29,-0.59,-0.22 l-2.39,0.96 c-0.5,-0.38,-1.03,-0.7,-1.62,-0.94 L14.4,2.81 c-0.04,-0.24,-0.24,-0.41,-0.48,-0.41 h-3.84 c-0.24,0,-0.43,0.17,-0.47,0.41 L9.25,5.35 C8.66,5.59,8.12,5.92,7.63,6.29 L5.24,5.33 c-0.22,-0.08,-0.47,0,-0.59,0.22 L2.74,8.87 C2.62,9.08,2.66,9.34,2.86,9.48 l2.03,1.58 C4.84,11.36,4.8,11.69,4.8,12 s0.02,0.64,0.07,0.94 l-2.03,1.58 c-0.18,0.14,-0.23,0.41,-0.12,0.61 l1.92,3.32 c0.12,0.22,0.37,0.29,0.59,0.22 l2.39,-0.96 c0.5,0.38,1.03,0.7,1.62,0.94 l0.36,2.54 c0.05,0.24,0.24,0.41,0.48,0.41 h3.84 c0.24,0,0.44,-0.17,0.47,-0.41 l0.36,-2.54 c0.59,-0.24,1.13,-0.56,1.62,-0.94 l2.39,0.96 c0.22,0.08,0.47,0,0.59,-0.22 l1.92,-3.32 c0.12,-0.22,0.07,-0.47,-0.12,-0.61 L19.14,12.94 Z M12,15.6 c-1.98,0,-3.6,-1.62,-3.6,-3.6 s1.62,-3.6,3.6,-3.6 s3.6,1.62,3.6,3.6 S13.98,15.6,12,15.6 Z")
    }
    val SettingsOutlined: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Outlined.Settings",
            "M19.43,12.98 c0.04,-0.32,0.07,-0.64,0.07,-0.98 c0,-0.34,-0.03,-0.66,-0.07,-0.98 l2.11,-1.65 c0.19,-0.15,0.24,-0.42,0.12,-0.64 l-2,-3.46 c-0.09,-0.16,-0.26,-0.25,-0.44,-0.25 c-0.06,0,-0.12,0.01,-0.17,0.03 l-2.49,1 c-0.52,-0.4,-1.08,-0.73,-1.69,-0.98 l-0.38,-2.65 C14.46,2.18,14.25,2,14,2 h-4 c-0.25,0,-0.46,0.18,-0.49,0.42 l-0.38,2.65 c-0.61,0.25,-1.17,0.59,-1.69,0.98 l-2.49,-1 c-0.06,-0.02,-0.12,-0.03,-0.18,-0.03 c-0.17,0,-0.34,0.09,-0.43,0.25 l-2,3.46 c-0.13,0.22,-0.07,0.49,0.12,0.64 l2.11,1.65 c-0.04,0.32,-0.07,0.65,-0.07,0.98 c0,0.33,0.03,0.66,0.07,0.98 l-2.11,1.65 c-0.19,0.15,-0.24,0.42,-0.12,0.64 l2,3.46 c0.09,0.16,0.26,0.25,0.44,0.25 c0.06,0,0.12,-0.01,0.17,-0.03 l2.49,-1 c0.52,0.4,1.08,0.73,1.69,0.98 l0.38,2.65 c0.03,0.24,0.24,0.42,0.49,0.42 h4 c0.25,0,0.46,-0.18,0.49,-0.42 l0.38,-2.65 c0.61,-0.25,1.17,-0.59,1.69,-0.98 l2.49,1 c0.06,0.02,0.12,0.03,0.18,0.03 c0.17,0,0.34,-0.09,0.43,-0.25 l2,-3.46 c0.12,-0.22,0.07,-0.49,-0.12,-0.64 L19.43,12.98 Z M17.45,11.27 c0.04,0.25,0.05,0.52,0.05,0.73 c0,0.21,-0.02,0.43,-0.05,0.73 l-0.14,1.13 l0.89,0.7 l1.08,0.84 l-0.7,1.21 l-1.27,-0.51 l-1.04,-0.42 l-0.9,0.68 c-0.43,0.32,-0.84,0.56,-1.25,0.73 l-1.06,0.43 l-0.16,1.13 L12.7,20 h-1.4 l-0.19,-1.35 l-0.16,-1.13 l-1.06,-0.43 c-0.43,-0.18,-0.83,-0.41,-1.23,-0.71 l-0.91,-0.7 l-1.06,0.43 l-1.27,0.51 l-0.7,-1.21 l1.08,-0.84 l0.89,-0.7 l-0.14,-1.13 C6.52,12.43,6.5,12.2,6.5,12 c0,-0.2,0.02,-0.43,0.05,-0.73 l0.14,-1.13 l-0.89,-0.7 l-1.08,-0.84 l0.7,-1.21 l1.27,0.51 l1.04,0.42 l0.9,-0.68 c0.43,-0.32,0.84,-0.56,1.25,-0.73 l1.06,-0.43 l0.16,-1.13 L11.3,4 h1.39 l0.19,1.35 l0.16,1.13 l1.06,0.43 c0.43,0.18,0.83,0.41,1.23,0.71 l0.91,0.7 l1.06,-0.43 l1.27,-0.51 l0.7,1.21 l-1.07,0.85 l-0.89,0.7 L17.45,11.27 Z M12,8 c-2.21,0,-4,1.79,-4,4 s1.79,4,4,4 s4,-1.79,4,-4 S14.21,8,12,8 Z M12,14 c-1.1,0,-2,-0.9,-2,-2 s0.9,-2,2,-2 s2,0.9,2,2 S13.1,14,12,14 Z")
    }
    val KeyboardArrowRight: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("AutoMirrored.Filled.KeyboardArrowRight",
            "M8.59,16.59 L13.17,12 L8.59,7.41 L10,6 l6,6 l-6,6 l-1.41,-1.41 Z", autoMirror = true)
    }
    val ArrowBack: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("AutoMirrored.Rounded.ArrowBack",
            "M19,11 H7.83 l4.88,-4.88 c0.39,-0.39,0.39,-1.03,0,-1.42 c-0.39,-0.39,-1.02,-0.39,-1.41,0 l-6.59,6.59 c-0.39,0.39,-0.39,1.02,0,1.41 l6.59,6.59 c0.39,0.39,1.02,0.39,1.41,0 c0.39,-0.39,0.39,-1.02,0,-1.41 L7.83,13 H19 c0.55,0,1,-0.45,1,-1 s-0.45,-1,-1,-1 Z",
            autoMirror = true)
    }
    val CouiBack: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        ImageVector.Builder("CouiBack", 24.dp, 24.dp, 24f, 24f, autoMirror = true).apply {
            addPath(
                addPathNodes("M15.2,4.8 L8.0,12.0 L15.2,19.2"),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.7f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }.build()
    }
    val CouiChevronRight: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        ImageVector.Builder("CouiChevronRight", 24.dp, 24.dp, 24f, 24f, autoMirror = true).apply {
            addPath(
                addPathNodes("M8.8,4.8 L16.0,12.0 L8.8,19.2"),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }.build()
    }
    val FilledCheck: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Filled.Check", "M9,16.17 L4.83,12 l-1.42,1.41 L9,19 L21,7 l-1.41,-1.41 Z")
    }
    val DisplaySettings: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Filled.DisplaySettings",
            "M20,3 H4 C2.89,3,2,3.89,2,5 v12 c0,1.1,0.89,2,2,2 h4 v2 h8 v-2 h4 c1.1,0,2,-0.9,2,-2 V5 C22,3.89,21.1,3,20,3 Z M20,17 H4 V5 h16 V17 Z",
            "M6,8.25 h8 v1.5 h-8 Z",
            "M16.5,9.75 l1.5,0 l0,-1.5 l-1.5,0 l0,-1.25 l-1.5,0 l0,4 l1.5,0 Z",
            "M10,12.25 h8 v1.5 h-8 Z",
            "M7.5,15 l1.5,0 l0,-4 l-1.5,0 l0,1.25 l-1.5,0 l0,1.5 l1.5,0 Z")
    }
    val OutlinedExtension: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Outlined.Extension",
            "M10.5,4.5 c0.28,0,0.5,0.22,0.5,0.5 v2 h6 v6 h2 c0.28,0,0.5,0.22,0.5,0.5 s-0.22,0.5,-0.5,0.5 h-2 v6 h-2.12 c-0.68,-1.75,-2.39,-3,-4.38,-3 s-3.7,1.25,-4.38,3 H4 v-2.12 c1.75,-0.68,3,-2.39,3,-4.38 c0,-1.99,-1.24,-3.7,-2.99,-4.38 L4,7 h6 V5 c0,-0.28,0.22,-0.5,0.5,-0.5 m0,-2 C9.12,2.5,8,3.62,8,5 H4 c-1.1,0,-1.99,0.9,-1.99,2 v3.8 h0.29 c1.49,0,2.7,1.21,2.7,2.7 s-1.21,2.7,-2.7,2.7 H2 V20 c0,1.1,0.9,2,2,2 h3.8 v-0.3 c0,-1.49,1.21,-2.7,2.7,-2.7 s2.7,1.21,2.7,2.7 v0.3 H17 c1.1,0,2,-0.9,2,-2 v-4 c1.38,0,2.5,-1.12,2.5,-2.5 S20.38,11,19,11 V7 c0,-1.1,-0.9,-2,-2,-2 h-4 c0,-1.38,-1.12,-2.5,-2.5,-2.5 Z")
    }
    val AccountBalanceWallet: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Rounded.AccountBalanceWallet",
            "M10,16 L10,8 c0,-1.1,0.89,-2,2,-2 h9 L21,5 c0,-1.1,-0.9,-2,-2,-2 L5,3 c-1.11,0,-2,0.9,-2,2 v14 c0,1.1,0.89,2,2,2 h14 c1.1,0,2,-0.9,2,-2 v-1 h-9 c-1.11,0,-2,-0.9,-2,-2 Z M13,8 c-0.55,0,-1,0.45,-1,1 v6 c0,0.55,0.45,1,1,1 h9 L22,8 h-9 Z M16,13.5 c-0.83,0,-1.5,-0.67,-1.5,-1.5 s0.67,-1.5,1.5,-1.5 s1.5,0.67,1.5,1.5 s-0.67,1.5,-1.5,1.5 Z")
    }
    val Check: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Rounded.Check",
            "M9,16.17 L5.53,12.7 c-0.39,-0.39,-1.02,-0.39,-1.41,0 c-0.39,0.39,-0.39,1.02,0,1.41 l4.18,4.18 c0.39,0.39,1.02,0.39,1.41,0 L20.29,7.71 c0.39,-0.39,0.39,-1.02,0,-1.41 c-0.39,-0.39,-1.02,-0.39,-1.41,0 L9,16.17 Z")
    }
    val CheckCircle: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Rounded.CheckCircle",
            "M12,2 C6.48,2,2,6.48,2,12 s4.48,10,10,10 s10,-4.48,10,-10 S17.52,2,12,2 Z M9.29,16.29 L5.7,12.7 c-0.39,-0.39,-0.39,-1.02,0,-1.41 c0.39,-0.39,1.02,-0.39,1.41,0 L10,14.17 l6.88,-6.88 c0.39,-0.39,1.02,-0.39,1.41,0 c0.39,0.39,0.39,1.02,0,1.41 l-7.59,7.59 c-0.38,0.39,-1.02,0.39,-1.41,0 Z")
    }
    val Close: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Rounded.Close",
            "M18.3,5.71 c-0.39,-0.39,-1.02,-0.39,-1.41,0 L12,10.59 L7.11,5.7 c-0.39,-0.39,-1.02,-0.39,-1.41,0 c-0.39,0.39,-0.39,1.02,0,1.41 L10.59,12 L5.7,16.89 c-0.39,0.39,-0.39,1.02,0,1.41 c0.39,0.39,1.02,0.39,1.41,0 L12,13.41 l4.89,4.89 c0.39,0.39,1.02,0.39,1.41,0 c0.39,-0.39,0.39,-1.02,0,-1.41 L13.41,12 l4.89,-4.89 c0.38,-0.38,0.38,-1.02,0,-1.4 Z")
    }
    val DashboardCustomize: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Rounded.DashboardCustomize",
            "M4,3 h6 c0.55,0,1,0.45,1,1 v6 c0,0.55,-0.45,1,-1,1 H4 c-0.55,0,-1,-0.45,-1,-1 V4 C3,3.45,3.45,3,4,3 Z M14,3 h6 c0.55,0,1,0.45,1,1 v6 c0,0.55,-0.45,1,-1,1 h-6 c-0.55,0,-1,-0.45,-1,-1 V4 C13,3.45,13.45,3,14,3 Z M4,13 h6 c0.55,0,1,0.45,1,1 v6 c0,0.55,-0.45,1,-1,1 H4 c-0.55,0,-1,-0.45,-1,-1 v-6 C3,13.45,3.45,13,4,13 Z M17,13 L17,13 c-0.55,0,-1,0.45,-1,1 v2 h-2 c-0.55,0,-1,0.45,-1,1 v0 c0,0.55,0.45,1,1,1 h2 v2 c0,0.55,0.45,1,1,1 h0 c0.55,0,1,-0.45,1,-1 v-2 h2 c0.55,0,1,-0.45,1,-1 v0 c0,-0.55,-0.45,-1,-1,-1 h-2 v-2 C18,13.45,17.55,13,17,13 Z")
    }
    val Extension: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Rounded.Extension",
            "M20.5,11 H19 V7 c0,-1.1,-0.9,-2,-2,-2 h-4 V3.5 C13,2.12,11.88,1,10.5,1 S8,2.12,8,3.5 V5 H4 c-1.1,0,-1.99,0.9,-1.99,2 v3.8 H3.5 c1.49,0,2.7,1.21,2.7,2.7 s-1.21,2.7,-2.7,2.7 H2 V20 c0,1.1,0.9,2,2,2 h3.8 v-1.5 c0,-1.49,1.21,-2.7,2.7,-2.7 s2.7,1.21,2.7,2.7 V22 H17 c1.1,0,2,-0.9,2,-2 v-4 h1.5 c1.38,0,2.5,-1.12,2.5,-2.5 S21.88,11,20.5,11 Z")
    }
    val HighlightOff: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Rounded.HighlightOff",
            "M13.89,8.7 L12,10.59 L10.11,8.7 c-0.39,-0.39,-1.02,-0.39,-1.41,0 c-0.39,0.39,-0.39,1.02,0,1.41 L10.59,12 L8.7,13.89 c-0.39,0.39,-0.39,1.02,0,1.41 c0.39,0.39,1.02,0.39,1.41,0 L12,13.41 l1.89,1.89 c0.39,0.39,1.02,0.39,1.41,0 c0.39,-0.39,0.39,-1.02,0,-1.41 L13.41,12 l1.89,-1.89 c0.39,-0.39,0.39,-1.02,0,-1.41 c-0.39,-0.38,-1.03,-0.38,-1.41,0 Z M12,2 C6.47,2,2,6.47,2,12 s4.47,10,10,10 s10,-4.47,10,-10 S17.53,2,12,2 Z M12,20 c-4.41,0,-8,-3.59,-8,-8 s3.59,-8,8,-8 s8,3.59,8,8 s-3.59,8,-8,8 Z")
    }
    val Info: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Rounded.Info",
            "M12,2 C6.48,2,2,6.48,2,12 s4.48,10,10,10 s10,-4.48,10,-10 S17.52,2,12,2 Z M12,17 c-0.55,0,-1,-0.45,-1,-1 v-4 c0,-0.55,0.45,-1,1,-1 s1,0.45,1,1 v4 c0,0.55,-0.45,1,-1,1 Z M13,9 h-2 L11,7 h2 v2 Z")
    }
    val OutlinedInfo: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Outlined.Info",
            "M11,7 h2 v2 h-2 V7 Z M11,11 h2 v6 h-2 V11 Z M12,2 C6.48,2,2,6.48,2,12 s4.48,10,10,10 s10,-4.48,10,-10 S17.52,2,12,2 Z M12,20 c-4.41,0,-8,-3.59,-8,-8 s3.59,-8,8,-8 s8,3.59,8,8 S16.41,20,12,20 Z")
    }
    val LockOpen: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Rounded.LockOpen",
            "M12,13 c-1.1,0,-2,0.9,-2,2 s0.9,2,2,2 s2,-0.9,2,-2 s-0.9,-2,-2,-2 Z M18,8 h-1 L17,6 c0,-2.76,-2.24,-5,-5,-5 c-2.28,0,-4.27,1.54,-4.84,3.75 c-0.14,0.54,0.18,1.08,0.72,1.22 c0.53,0.14,1.08,-0.18,1.22,-0.72 C9.44,3.93,10.63,3,12,3 c1.65,0,3,1.35,3,3 v2 L6,8 c-1.1,0,-2,0.9,-2,2 v10 c0,1.1,0.9,2,2,2 h12 c1.1,0,2,-0.9,2,-2 L20,10 c0,-1.1,-0.9,-2,-2,-2 Z M18,19 c0,0.55,-0.45,1,-1,1 L7,20 c-0.55,0,-1,-0.45,-1,-1 v-8 c0,-0.55,0.45,-1,1,-1 h10 c0.55,0,1,0.45,1,1 v8 Z")
    }
    val Mic: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Rounded.Mic",
            "M12,14 c1.66,0,3,-1.34,3,-3 L15,5 c0,-1.66,-1.34,-3,-3,-3 S9,3.34,9,5 v6 c0,1.66,1.34,3,3,3 Z M17.91,11 c-0.49,0,-0.9,0.36,-0.98,0.85 C16.52,14.2,14.47,16,12,16 s-4.52,-1.8,-4.93,-4.15 c-0.08,-0.49,-0.49,-0.85,-0.98,-0.85 c-0.61,0,-1.09,0.54,-1,1.14 c0.49,3,2.89,5.35,5.91,5.78 L11,20 c0,0.55,0.45,1,1,1 s1,-0.45,1,-1 v-2.08 c3.02,-0.43,5.42,-2.78,5.91,-5.78 c0.1,-0.6,-0.39,-1.14,-1,-1.14 Z")
    }
    val PhotoLibrary: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Rounded.PhotoLibrary",
            "M22,16 L22,4 c0,-1.1,-0.9,-2,-2,-2 L8,2 c-1.1,0,-2,0.9,-2,2 v12 c0,1.1,0.9,2,2,2 h12 c1.1,0,2,-0.9,2,-2 Z M11.4,12.53 l1.63,2.18 l2.58,-3.22 c0.2,-0.25,0.58,-0.25,0.78,0 l2.96,3.7 c0.26,0.33,0.03,0.81,-0.39,0.81 L9,16 c-0.41,0,-0.65,-0.47,-0.4,-0.8 l2,-2.67 c0.2,-0.26,0.6,-0.26,0.8,0 Z M2,7 v13 c0,1.1,0.9,2,2,2 h13 c0.55,0,1,-0.45,1,-1 s-0.45,-1,-1,-1 L5,20 c-0.55,0,-1,-0.45,-1,-1 L4,7 c0,-0.55,-0.45,-1,-1,-1 s-1,0.45,-1,1 Z")
    }
    val RecordVoiceOver: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Rounded.RecordVoiceOver",
            "M9,9 m-4,0 a4,4,0,1,1,8,0 a4,4,0,1,1,-8,0",
            "M9,15 c-2.67,0,-8,1.34,-8,4 v1 c0,0.55,0.45,1,1,1 h14 c0.55,0,1,-0.45,1,-1 v-1 c0,-2.66,-5.33,-4,-8,-4 Z M15.47,7.77 c0.32,0.79,0.32,1.67,0,2.46 c-0.19,0.47,-0.11,1,0.25,1.36 l0.03,0.03 c0.58,0.58,1.57,0.46,1.95,-0.27 c0.76,-1.45,0.76,-3.15,-0.02,-4.66 c-0.38,-0.74,-1.38,-0.88,-1.97,-0.29 l-0.01,0.01 c-0.34,0.35,-0.42,0.89,-0.23,1.36 Z M19.18,2.89 c-0.4,0.4,-0.46,1.02,-0.13,1.48 c1.97,2.74,1.96,6.41,-0.03,9.25 c-0.32,0.45,-0.25,1.07,0.14,1.46 l0.03,0.03 c0.49,0.49,1.32,0.45,1.74,-0.1 c2.75,-3.54,2.76,-8.37,0,-12.02 c-0.42,-0.55,-1.26,-0.59,-1.75,-0.1 Z")
    }
    val Search: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Rounded.Search",
            "M15.5,14 h-0.79 l-0.28,-0.27 c1.2,-1.4,1.82,-3.31,1.48,-5.34 c-0.47,-2.78,-2.79,-5,-5.59,-5.34 c-4.23,-0.52,-7.79,3.04,-7.27,7.27 c0.34,2.8,2.56,5.12,5.34,5.59 c2.03,0.34,3.94,-0.28,5.34,-1.48 l0.27,0.28 v0.79 l4.25,4.25 c0.41,0.41,1.08,0.41,1.49,0 c0.41,-0.41,0.41,-1.08,0,-1.49 L15.5,14 Z M9.5,14 C7.01,14,5,11.99,5,9.5 S7.01,5,9.5,5 S14,7.01,14,9.5 S11.99,14,9.5,14 Z")
    }
    val SettingsSuggest: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Rounded.SettingsSuggest",
            "M18.04,7.99 l-0.63,-1.4 l-1.4,-0.63 c-0.39,-0.18,-0.39,-0.73,0,-0.91 l1.4,-0.63 l0.63,-1.4 c0.18,-0.39,0.73,-0.39,0.91,0 l0.63,1.4 l1.4,0.63 c0.39,0.18,0.39,0.73,0,0.91 l-1.4,0.63 l-0.63,1.4 C18.78,8.38,18.22,8.38,18.04,7.99 Z M21.28,12.72 L20.96,12 c-0.18,-0.39,-0.73,-0.39,-0.91,0 l-0.32,0.72 L19,13.04 c-0.39,0.18,-0.39,0.73,0,0.91 l0.72,0.32 L20.04,15 c0.18,0.39,0.73,0.39,0.91,0 l0.32,-0.72 L22,13.96 c0.39,-0.18,0.39,-0.73,0,-0.91 L21.28,12.72 Z M16.24,14.37 l1.23,0.93 c0.4,0.3,0.51,0.86,0.26,1.3 l-1.62,2.8 c-0.25,0.44,-0.79,0.62,-1.25,0.42 l-1.43,-0.6 c-0.2,0.13,-0.42,0.26,-0.64,0.37 l-0.19,1.54 c-0.06,0.5,-0.49,0.88,-0.99,0.88 H8.38 c-0.5,0,-0.93,-0.38,-0.99,-0.88 L7.2,19.59 c-0.22,-0.11,-0.43,-0.23,-0.64,-0.37 l-1.43,0.6 c-0.46,0.2,-1,0.02,-1.25,-0.42 l-1.62,-2.8 c-0.25,-0.44,-0.14,-0.99,0.26,-1.3 l1.23,-0.93 C3.75,14.25,3.75,14.12,3.75,14 s0,-0.25,0.01,-0.37 L2.53,12.7 c-0.4,-0.3,-0.51,-0.86,-0.26,-1.3 l1.62,-2.8 c0.25,-0.44,0.79,-0.62,1.25,-0.42 l1.43,0.6 c0.2,-0.13,0.42,-0.26,0.64,-0.37 l0.19,-1.54 C7.45,6.38,7.88,6,8.38,6 h3.23 c0.5,0,0.93,0.38,0.99,0.88 l0.19,1.54 c0.22,0.11,0.43,0.23,0.64,0.37 l1.43,-0.6 c0.46,-0.2,1,-0.02,1.25,0.42 l1.62,2.8 c0.25,0.44,0.14,0.99,-0.26,1.3 l-1.23,0.93 c0.01,0.12,0.01,0.24,0.01,0.37 S16.25,14.25,16.24,14.37 Z M13,14 c0,-1.66,-1.34,-3,-3,-3 s-3,1.34,-3,3 s1.34,3,3,3 S13,15.66,13,14 Z")
    }
    val TouchApp: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Rounded.TouchApp",
            "M8.79,9.24 V5.5 c0,-1.38,1.12,-2.5,2.5,-2.5 s2.5,1.12,2.5,2.5 v3.74 c1.21,-0.81,2,-2.18,2,-3.74 c0,-2.49,-2.01,-4.5,-4.5,-4.5 s-4.5,2.01,-4.5,4.5 C6.79,7.06,7.58,8.43,8.79,9.24 Z M14.29,11.71 c-0.28,-0.14,-0.58,-0.21,-0.89,-0.21 h-0.61 v-6 c0,-0.83,-0.67,-1.5,-1.5,-1.5 s-1.5,0.67,-1.5,1.5 v10.74 l-3.44,-0.72 c-0.37,-0.08,-0.76,0.04,-1.03,0.31 c-0.43,0.44,-0.43,1.14,0,1.58 l4.01,4.01 C9.71,21.79,10.22,22,10.75,22 h6.1 c1,0,1.84,-0.73,1.98,-1.72 l0.63,-4.47 c0.12,-0.85,-0.32,-1.69,-1.09,-2.07 L14.29,11.71 Z")
    }
    val VisibilityOff: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Rounded.VisibilityOff",
            "M12,6.5 c2.76,0,5,2.24,5,5 c0,0.51,-0.1,1,-0.24,1.46 l3.06,3.06 c1.39,-1.23,2.49,-2.77,3.18,-4.53 C21.27,7.11,17,4,12,4 c-1.27,0,-2.49,0.2,-3.64,0.57 l2.17,2.17 c0.47,-0.14,0.96,-0.24,1.47,-0.24 Z M2.71,3.16 c-0.39,0.39,-0.39,1.02,0,1.41 l1.97,1.97 C3.06,7.83,1.77,9.53,1,11.5 C2.73,15.89,7,19,12,19 c1.52,0,2.97,-0.3,4.31,-0.82 l2.72,2.72 c0.39,0.39,1.02,0.39,1.41,0 c0.39,-0.39,0.39,-1.02,0,-1.41 L4.13,3.16 c-0.39,-0.39,-1.03,-0.39,-1.42,0 Z M12,16.5 c-2.76,0,-5,-2.24,-5,-5 c0,-0.77,0.18,-1.5,0.49,-2.14 l1.57,1.57 c-0.03,0.18,-0.06,0.37,-0.06,0.57 c0,1.66,1.34,3,3,3 c0.2,0,0.38,-0.03,0.57,-0.07 L14.14,16 c-0.65,0.32,-1.37,0.5,-2.14,0.5 Z M14.97,11.17 c-0.15,-1.4,-1.25,-2.49,-2.64,-2.64 l2.64,2.64 Z")
    }
    val DirectionsCar: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
        material("Rounded.DirectionsCar",
            "M18.92,6.01 C18.72,5.42,18.16,5,17.5,5 h-11 c-0.66,0,-1.21,0.42,-1.42,1.01 L3,12 v8 c0,0.55,0.45,1,1,1 h1 c0.55,0,1,-0.45,1,-1 v-1 h12 v1 c0,0.55,0.45,1,1,1 h1 c0.55,0,1,-0.45,1,-1 v-8 l-2.08,-5.99 Z M6.85,7 h10.29 l1.08,3.11 H5.77 L6.85,7 Z M19,17 H5 v-5 h14 v5 Z",
            "M7.5,14.5 m-1.5,0 a1.5,1.5,0,1,1,3,0 a1.5,1.5,0,1,1,-3,0",
            "M16.5,14.5 m-1.5,0 a1.5,1.5,0,1,1,3,0 a1.5,1.5,0,1,1,-3,0")
    }
}
