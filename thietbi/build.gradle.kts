// Mô-đun CHỈ để kiểm thử Đợt C: chạy đúng mã giao diện trong app/src/main trên Android mô phỏng (Robolectric).
// Không nằm trong ứng dụng; chỉ được nạp khi chạy: gradle -PthietBi :thietbi:testDebugUnitTest
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.vietkey.keyboard"
    compileSdk = 36
    defaultConfig { minSdk = 26 }
    sourceSets["main"].apply {
        manifest.srcFile("../app/src/main/AndroidManifest.xml")
        java.srcDirs("../app/src/main/java")
        res.srcDirs("../app/src/main/res")
        assets.srcDirs("../app/src/main/assets")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions.unitTests.isIncludeAndroidResources = true
    testOptions.unitTests.all { t ->
        t.maxHeapSize = "3g"
        // thư mục chứa android-all-instrumented-*.jar khi máy không tải trực tiếp được
        (project.findProperty("thietBiSdk") as String?)?.let { t.systemProperty("robolectric.dependency.dir", it); t.systemProperty("robolectric.offline", "true") }
    }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("com.google.android.material:material:1.12.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16") {
        // thư viện vẽ ảnh (rất nặng), chỉ DrawTest trên GitHub cần
        if (System.getenv("CI") == null) exclude(module = "nativeruntime-dist-compat")
    }
}
