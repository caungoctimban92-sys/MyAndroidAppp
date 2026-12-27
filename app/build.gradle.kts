import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.vietkey.keyboard"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.vietkey.keyboard"
        minSdk = 26
        targetSdk = 36
        // Số phiên bản tự tăng theo lần build trên GitHub Actions (github.run_number)
        val buildNumber = (System.getenv("VERSION_CODE") ?: "1").toInt()
        val baseVersion = project.property("VERSION_BASE") as String
        versionCode = buildNumber
        versionName = "$baseVersion.$buildNumber"
    }

    // Khóa ký cố định → mỗi bản mới cài đè (cập nhật) lên bản cũ được.
    // File khóa đã mã hóa nằm trong repo; mật khẩu lấy từ GitHub Secret VIETKEY_KEY_PASSWORD.
    val keyPassword = System.getenv("VIETKEY_KEY_PASSWORD")
    val keystoreFile = rootProject.file("keystore/vietkey.jks")
    val hasReleaseKey = !keyPassword.isNullOrEmpty() && keystoreFile.exists()
    signingConfigs {
        // Khóa thử cố định trong repo → các bản thử (test-build) cài đè lên nhau được.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            this.keyPassword = "android"
        }
        if (hasReleaseKey) {
            create("vietkey") {
                storeFile = keystoreFile
                storePassword = keyPassword
                keyAlias = "vietkey"
                this.keyPassword = keyPassword
                storeType = "PKCS12"
            }
        }
    }

    buildTypes {
        debug {
            if (hasReleaseKey) signingConfig = signingConfigs.getByName("vietkey")
        }
        release {
            // R8: thu gọn & tối ưu mã → APK nhỏ hơn, khởi động nhanh hơn
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName(if (hasReleaseKey) "vietkey" else "debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Chỉ cho unit test (src/test): hàm Android không có trên máy tính trả về giá trị rỗng. Không ảnh hưởng APK.
    testOptions.unitTests.isReturnDefaultValues = true
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("com.google.android.material:material:1.12.0")
    testImplementation("junit:junit:4.13.2")
}
