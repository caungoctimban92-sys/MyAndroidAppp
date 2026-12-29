pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "VietKey"
include(":app")
// Kiểm thử Đợt C trên Android mô phỏng, chỉ khi yêu cầu (gradle -PthietBi …); bản build ứng dụng không đổi.
if (providers.gradleProperty("thietBi").isPresent) include(":thietbi")

if (providers.gradleProperty("oNhap").isPresent) { include(":onhap"); project(":onhap").projectDir = file("thu-va-nong/o-nhap") }
