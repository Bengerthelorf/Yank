plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}

providers.environmentVariable("YANK_BUILD_ROOT").orNull?.let { output ->
    subprojects { layout.buildDirectory.set(file("$output/$name")) }
}
