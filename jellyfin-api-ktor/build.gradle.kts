import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
	alias(libs.plugins.kotlin.multiplatform)
	alias(forkLibs.plugins.ksp)
	alias(libs.plugins.kotest)
	alias(libs.plugins.dokka)
	alias(libs.plugins.android.library)
}

kotlin {
	explicitApi()
	applyDefaultHierarchyTemplate()

	jvm {
		compilerOptions {
			jvmTarget = JvmTarget.JVM_1_8
		}
	}

	android {
		namespace = "org.jellyfin.sdk.api.ktor"
		compileSdk = libs.versions.android.sdk.compile.get().toInt()
		minSdk = libs.versions.android.sdk.min.get().toInt()

		compilerOptions {
			jvmTarget = JvmTarget.JVM_1_8
		}

		withHostTest {}

		lint {
			lintConfig = file("$rootDir/android-lint.xml")
			abortOnError = false
		}
	}

	iosArm64()
	iosSimulatorArm64()

	js {
		browser {
			testTask { enabled = false }
		}
		nodejs()
	}

	@OptIn(ExperimentalWasmDsl::class)
	wasmJs {
		browser {
			testTask { enabled = false }
		}
		nodejs()
	}

	jvmToolchain(21)

	sourceSets {
		all {
			languageSettings {
				progressiveMode = true
			}
		}

		val commonMain by getting {
			dependencies {
				api(projects.jellyfinApi)
				implementation(projects.jellyfinModel)

				implementation(libs.kotlinx.coroutines)
				implementation(libs.kotlinx.serialization.json)

				// The HttpClient and its configuration are part of the public API
				api(forkLibs.ktor.client.core)

				implementation(libs.kotlin.logging)
			}
		}

		// JVM and Android engines throw the same exceptions
		val jvmCommonMain by creating {
			dependsOn(commonMain)
		}

		val jvmMain by getting {
			dependsOn(jvmCommonMain)

			dependencies {
				implementation(forkLibs.ktor.client.cio)
			}
		}

		// Android uses the OkHttp engine, matching the okhttp based default client of jellyfin-core on Android
		val androidMain by getting {
			dependsOn(jvmCommonMain)

			dependencies {
				implementation(forkLibs.ktor.client.okhttp)
			}
		}

		val iosMain by getting {
			dependencies {
				implementation(forkLibs.ktor.client.darwin)
			}
		}

		val webMain by getting {
			dependencies {
				implementation(forkLibs.ktor.client.js)
			}
		}

		val commonTest by getting {
			dependencies {
				implementation(libs.kotlinx.coroutines)
				implementation(libs.kotlinx.coroutines.test)
				implementation(libs.kotest.framework.engine)
				implementation(libs.kotest.assertions)
				implementation(forkLibs.ktor.client.mock)
			}
		}

		val jvmTest by getting {
			dependencies {
				implementation(libs.slf4j.simple)
				implementation(libs.kotest.runner.junit5)
				// Versioned with upstream's okhttp
				implementation("com.squareup.okhttp3:mockwebserver3:${libs.versions.okhttp.get()}")
				implementation("com.squareup.okhttp3:okhttp-tls:${libs.versions.okhttp.get()}")
				implementation(projects.jellyfinApiOkhttp)
			}
		}

		val androidHostTest by getting {
			dependencies {
				implementation(libs.slf4j.simple)
				implementation(libs.kotest.runner.junit5)
			}
		}
	}
}

enablePublishing {
	val javadocJar by tasks.registering(Jar::class) {
		dependsOn(tasks.dokkaGeneratePublicationHtml)
		from(tasks.dokkaGeneratePublicationHtml.flatMap { it.outputDirectory })
		archiveClassifier.set("javadoc")
	}

	publications.withType<MavenPublication> {
		artifact(javadocJar)
	}
}

// Kotest uses inline functions built for JVM 11
listOf("compileTestKotlinJvm", "compileAndroidHostTest").forEach { name ->
	tasks.named<KotlinCompile>(name) {
		compilerOptions.jvmTarget = JvmTarget.JVM_11
	}
}
