import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
	alias(libs.plugins.kotlin.multiplatform)
	alias(libs.plugins.dokka)
}

kotlin {
	explicitApi()
	applyDefaultHierarchyTemplate()

	jvm {
		compilerOptions {
			jvmTarget = JvmTarget.JVM_1_8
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

				implementation(libs.ktor.client.core)

				implementation(libs.kotlin.logging)
			}
		}

		val jvmMain by getting {
			dependencies {
				implementation(libs.ktor.client.cio)
			}
		}

		val iosMain by getting {
			dependencies {
				implementation(libs.ktor.client.darwin)
			}
		}

		val webMain by getting {
			dependencies {
				implementation(libs.ktor.client.js)
			}
		}

		val commonTest by getting {
			dependencies {
				implementation(libs.kotlinx.coroutines)
				implementation(libs.kotlinx.coroutines.test)
				implementation(libs.kotest.framework.engine)
				implementation(libs.kotest.assertions)
				implementation(libs.ktor.client.mock)
			}
		}

		val jvmTest by getting {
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
tasks.named<KotlinCompile>("compileTestKotlinJvm") {
	compilerOptions.jvmTarget = JvmTarget.JVM_11
}
