plugins {
	id("com.android.application")
	id("org.jetbrains.kotlin.android")
}

android {
	namespace = "io.github.rickybrent.minimal_symlayer_keyboard"
	compileSdk = 34

	defaultConfig {
		applicationId = "io.github.minimal_symlayer_keyboard.kr"
		minSdk = 29
		targetSdk = 33
		versionCode = 18
		versionName = "0.82.3-kr18"
		testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
	}

	buildTypes {
		buildFeatures { buildConfig = true }
		debug {
			applicationIdSuffix = ".dev"
		}
		release {
			isMinifyEnabled = false
			proguardFiles(
				getDefaultProguardFile("proguard-android-optimize.txt"),
				"proguard-rules.pro"
			)
			signingConfig = signingConfigs.getByName("debug")
		}
	}
	// The Korean fonts, shared with the memo app.
	sourceSets["main"].res.srcDir("../shared/res")
	// 말하기 (on-device dictation), the same code in both apps.
	sourceSets["main"].java.srcDir("../shared/java")
	compileOptions {
		sourceCompatibility = JavaVersion.VERSION_1_8
		targetCompatibility = JavaVersion.VERSION_1_8
	}
	kotlinOptions {
		jvmTarget = "1.8"
	}
}

dependencies {

	implementation("androidx.core:core-ktx:1.9.0")
	implementation("androidx.appcompat:appcompat:1.6.1")
	implementation("com.google.android.material:material:1.11.0")
	implementation("androidx.preference:preference-ktx:1.2.1")
	testImplementation("junit:junit:4.13.2")
	androidTestImplementation("androidx.test.ext:junit:1.1.5")
	androidTestImplementation("androidx.test.espresso:espresso-core:3.5.1")
}