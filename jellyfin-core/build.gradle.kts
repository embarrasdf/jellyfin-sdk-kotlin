import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
	alias(libs.plugins.kotlin.multiplatform)
	alias(forkLibs.plugins.ksp)
	alias(libs.plugins.kotest)
	alias(libs.plugins.dokka)
	alias(libs.plugins.android.library)
	alias(libs.plugins.animalsniffer)
}

kotlin {
	explicitApi()

	jvm {
		compilerOptions {
			jvmTarget = JvmTarget.JVM_1_8
		}
	}

	android {
		namespace = "org.jellyfin.sdk"
		compileSdk = libs.versions.android.sdk.compile.get().toInt()
		minSdk = libs.versions.android.sdk.min.get().toInt()

		compilerOptions {
			jvmTarget = JvmTarget.JVM_1_8
		}

		withHostTest {}

		@Suppress("UnstableApiUsage")
		optimization {
			minify = false

			consumerKeepRules.apply {
				publish = true
				file("proguard-rules.pro")
			}
		}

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

	applyDefaultHierarchyTemplate()

	sourceSets {
		all {
			languageSettings {
				progressiveMode = true
			}
		}

		val commonMain by getting {
			dependencies {
				api(projects.jellyfinApi)
				api(projects.jellyfinModel)

				implementation(libs.kotlinx.coroutines)
				implementation(forkLibs.kotlinx.datetime)
				implementation(libs.kotlinx.serialization.json)

				// Logging
				implementation(libs.kotlin.logging)
			}
		}

		// JVM and Android share the okhttp client as their default HTTP implementation.
		val jvmCommonMain by creating {
			dependsOn(commonMain)

			dependencies {
				api(projects.jellyfinApiOkhttp)

				implementation(libs.okhttp)
			}
		}

		val jvmMain by getting {
			dependsOn(jvmCommonMain)
		}

		val androidMain by getting {
			dependsOn(jvmCommonMain)
		}

		// Apple and web targets use the multiplatform Ktor client as their default HTTP implementation.
		val nonJvmMain by creating {
			dependsOn(commonMain)

			dependencies {
				api(projects.jellyfinApiKtor)
			}
		}

		val nativeMain by getting {
			dependsOn(nonJvmMain)
		}

		val webMain by getting {
			dependsOn(nonJvmMain)
		}

		val commonTest by getting {
			dependencies {
				implementation(libs.kotlinx.coroutines)
				implementation(libs.kotlinx.coroutines.test)
				implementation(libs.kotest.framework.engine)
				implementation(libs.kotest.assertions)
			}
		}

		val jvmCommonTest by creating {
			dependsOn(commonTest)
			dependencies {
				implementation(libs.slf4j.simple)
				implementation(libs.kotest.runner.junit5)
			}
		}

		val jvmTest by getting {
			dependsOn(jvmCommonTest)
		}

		val androidHostTest by getting {
			dependsOn(jvmCommonTest)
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

dependencies.signature(libs.gummybears.api19) {
	artifact {
		classifier = "coreLib2"
		type = "signature"
	}
}

// Kotest uses inline functions built for JVM 11
listOf("compileTestKotlinJvm", "compileAndroidHostTest").forEach { name ->
	tasks.named<KotlinCompile>(name) {
		compilerOptions.jvmTarget = JvmTarget.JVM_11
	}
}
