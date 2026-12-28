enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

rootProject.name = "jellyfin-sdk-kotlin"

// Core
include(":jellyfin-core")
include(":jellyfin-model")
include(":jellyfin-api")
include(":jellyfin-api-okhttp")
include(":jellyfin-api-ktor")

// Code generation
include(":openapi-generator")

// Samples
include(":samples:kotlin-cli")

pluginManagement {
	repositories {
		gradlePluginPortal()
		mavenCentral()
		google()
	}
}

// Dependencies only used by this fork
dependencyResolutionManagement {
	versionCatalogs {
		create("forkLibs") {
			from(files("gradle/fork.versions.toml"))
		}
	}
}
