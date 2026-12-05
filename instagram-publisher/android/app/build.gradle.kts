plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "run.velixir.igpublisher"
    compileSdk = 35

    defaultConfig {
        applicationId = "run.velixir.igpublisher"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        /*
         * ── CREDENCIAIS DO APP META ──────────────────────────────────────────
         *
         * O App ID do Meta NÃO é segredo (ele aparece na URL de OAuth), mas o
         * valor real é da conta da usuária — então ele entra por propriedade de
         * build, não fica fixo no código:
         *
         *   ./gradlew assembleRelease -PmetaAppId=1234567890
         *
         * Sem ele o app compila e abre, mas a tela de login avisa que falta
         * configurar. Não inventamos um App ID: um valor falso faria o OAuth
         * falhar com uma mensagem confusa em vez de dizer o que falta.
         */
        val metaAppId = (project.findProperty("metaAppId") as String?) ?: ""
        buildConfigField("String", "META_APP_ID", "\"$metaAppId\"")

        /*
         * App Secret do Meta — OPCIONAL e, por padrão, VAZIO.
         *
         * O App Secret é um segredo de servidor. Embuti-lo num APK é uma má
         * prática: qualquer um que descompile o app o extrai. Ele só é usado
         * aqui para ESTENDER o token de curta para longa duração, e o Meta
         * aceita esse passo sem o secret quando o app é público.
         *
         * Se a usuária quiser a sessão de ~60 dias e o Meta exigir o secret,
         * ela pode compilar com -PmetaAppSecret=... sabendo do risco. Sem ele,
         * o app usa o token de curta duração e a sessão dura menos — funciona,
         * só pede login com mais frequência. Não fingimos o contrário.
         */
        val metaAppSecret = (project.findProperty("metaAppSecret") as String?) ?: ""
        buildConfigField("String", "META_APP_SECRET", "\"$metaAppSecret\"")

        /*
         * Redirect URI do OAuth. O esquema é o applicationId + "://oauth" — é o
         * que se cadastra em "URI de redirecionamento do OAuth válido" no painel
         * do app Meta. Não é um endereço de servidor: o app captura o retorno
         * pelo Intent filter declarado no AndroidManifest.
         */
        buildConfigField("String", "REDIRECT_URI", "\"run.velixir.igpublisher://oauth\"")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    signingConfigs {
        create("release") {
            val ks = System.getenv("MF_KEYSTORE")
            if (!ks.isNullOrBlank() && file(ks).exists()) {
                storeFile = file(ks)
                storePassword = System.getenv("MF_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("MF_KEY_ALIAS") ?: "movieflix"
                keyPassword = System.getenv("MF_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            val ks = System.getenv("MF_KEYSTORE")
            if (!ks.isNullOrBlank() && file(ks).exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // OkHttp: upload resumível em streaming (não carrega o vídeo inteiro na RAM)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Sessão cifrada com chave do Android Keystore (o token é credencial)
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    // Corrotinas: a fila roda em viewModelScope e usa StateFlow.
    // Vem transitivamente pelo lifecycle, mas declarar explicitamente evita
    // que uma atualização de dependência a remova sem aviso.
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
