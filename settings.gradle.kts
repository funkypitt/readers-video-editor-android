pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "ReadersVideoEditor"
include(":app")

// Speech on the phone (whisper.cpp, llama.cpp, the models), shared with the sibling apps
// as a git submodule: the transcription comes from there.
include(":speech")
