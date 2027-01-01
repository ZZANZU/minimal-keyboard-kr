plugins {
	id("com.android.application")
	id("org.jetbrains.kotlin.android")
}

// Minimal Memo: the quick memos of Minimal Kit KR as an app of their own. It has internet access
// (for the map), which the keyboard deliberately does not.
android {
	namespace = "io.github.zzanzu.minimalmemo"
	compileSdk = 34

	defaultConfig {
		applicationId = "io.github.zzanzu.minimalmemo"
		minSdk = 29
		targetSdk = 33
		versionCode = 5
		versionName = "0.2.3"
	}

	buildTypes {
		buildFeatures { buildConfig = true }
		debug {
			applicationIdSuffix = ".dev"
		}
		release {
			isMinifyEnabled = false
			// The same key as the keyboard: that is how the two apps recognise each other.
			signingConfig = signingConfigs.getByName("debug")
		}
	}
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
	implementation("androidx.documentfile:documentfile:1.0.1")
	testImplementation("junit:junit:4.13.2")
}
