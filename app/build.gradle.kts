import java.security.MessageDigest
import java.util.Properties

plugins {
    id("com.android.application")
}

// 离线依赖版本固定（详见 app/dependency-pins.gradle 顶部说明）
apply(from = "dependency-pins.gradle")

android {
    namespace = "com.qiyi.board"
    compileSdk = 35

    defaultConfig {
        // 与之前的调试版并存，不读旧版持久化的自由编辑模式或搜索参数。
        applicationId = "com.qiyi.gomoku"
        // minSdk 29：两个引擎的原生构建目标就是 API 29
        // （Pikafish src/Makefile:610 用 aarch64-linux-android29-clang++），
        // 且 ProcessBuilder 直接执行 nativeLibraryDir 下的 PIE 可执行文件这条路径在 API 29 上最明确。
        minSdk = 29
        targetSdk = 35
        versionCode = 12
        versionName = "2.1.1"

        // 首版目标 ABI：仅 arm64（引擎以 PIE 可执行文件放入 jniLibs/arm64-v8a）
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // 引擎以「PIE 可执行文件」形式随 APK 分发，必须让它被解压到 nativeLibraryDir。
    //
    // useLegacyPackaging = true  →  AGP 设置 extractNativeLibs=true，安装时把 lib/ 解压到磁盘，
    //                              于是 nativeLibraryDir 下是真实文件、有执行权限，可以 exec。
    //                              若保持默认的 false（extractNativeLibs=false），.so 会留在 APK 内
    //                              直接 mmap，磁盘上没有可执行文件，ProcessBuilder 将无法启动引擎。
    //
    // 代价：APK 安装后占用更多磁盘（引擎二进制被解压一份）。这是本方案的必要取舍。
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    // 引擎数据必须在 APK 里保持未压缩：NNUE 权重与 Rapfi 的 lz4 模型由原生代码按偏移直接读取，
    // 被 aapt 压缩后就取不到原始字节（config.toml 同样不压缩，便于打包后直接核对内容）。
    androidResources {
        noCompress += listOf("nnue", "lz4", "toml")
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.all { it.systemProperty("qiyi.project.root", rootProject.projectDir.absolutePath) }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }
}

// 配置和许可是文本，Git 在 Windows 上会把 LF 变成 CRLF。
// 打包前按磁盘上的实际字节重写清单里这两项，避免 LF 检出对不上写死的大小。
tasks.register("refreshTextAssetManifest") {
    doLast {
        val manifest = file("src/main/assets/engine-manifest.properties")
        val text = manifest.readText()
        var next = text
        for (name in listOf("rapfi/config.toml", "rapfi/Networks-LICENSE-CC0.txt")) {
            val asset = file("src/main/assets/$name")
            if (!asset.isFile) continue
            val bytes = asset.readBytes()
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(bytes).joinToString("") { b -> "%02x".format(b) }
            next = next.replace(Regex("$name\\.size=\\d+"), "$name.size=${bytes.size}")
            next = next.replace(Regex("$name\\.sha256=[0-9a-f]+"), "$name.sha256=$digest")
        }
        if (next != text) {
            manifest.writeText(next)
        }
    }
}
tasks.named("preBuild") { dependsOn("refreshTextAssetManifest") }

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")

    testImplementation("junit:junit:4.13.2")
}

// 打印本次构建实际使用的工具链路径，便于归档到 build-logs（只读探测，不做安装）
tasks.register("printToolchain") {
    doLast {
        val local = Properties().apply {
            rootProject.file("local.properties").inputStream().use { load(it) }
        }
        println("sdk.dir   = " + local.getProperty("sdk.dir"))
        println("java.home = " + System.getProperty("java.home"))
        println("gradle    = " + gradle.gradleVersion)
    }
}
