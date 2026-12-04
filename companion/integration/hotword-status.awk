# Keep initialization, destruction and detector type within the same session.
function flush() {
    if (google && initialized != "" && destroyed != "" && type != "") {
        complete++
        if (initialized == "true" && destroyed == "false") {
            if (type == "trusted_hotword_dsp") dsp = 1
            if (type == "trusted_hotword_software") software = 1
        }
    }
    initialized = destroyed = ""
    type = ""
}
/VOICE INTERACTION/ { available = 1 }
/^[[:space:]]*\(No active implementation\)[[:space:]]*$/ { counted = 1 }
/mComponent=/ {
    flush()
    component = 1
    google = ($0 ~ /mComponent=com\.google\.android\.googlequicksearchbox\//)
    if (google) pending = 1
}
/mCallback=/ { flush() }
/^[[:space:]]*No Hotword detection connection[[:space:]]*$/ && component {
    counted = 1
    if (google) pending = 0
}
/Num of DetectorSession\(s\)=[0-9]+[[:space:]]*$/ && component {
    counted = 1
    if (google) {
        split($0, fields, "=")
        expected += fields[2]
        pending = 0
    }
}
/Active session:/ { flush(); component = google = 0 }
/mInitialized=(true|false)[[:space:]]*$/ { initialized = ($0 ~ /mInitialized=true/) ? "true" : "false" }
/mDestroyed=(true|false)[[:space:]]*$/ { destroyed = ($0 ~ /mDestroyed=true/) ? "true" : "false" }
/DetectorType=/ { type = $0; sub(/^.*DetectorType=/, "", type); sub(/[[:space:]]+$/, "", type) }
END {
    flush()
    print (!available ? "unknown" : dsp ? "dsp" : software ? "software" : counted && !pending && complete == expected ? "inactive" : "unknown")
}
