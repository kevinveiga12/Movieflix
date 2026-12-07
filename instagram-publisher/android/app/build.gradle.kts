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
        versionCode = 4
        versionName = "1.3.0"

        /*
         * ── ENDEREÇO DO SERVIDOR ────────────────────────────────────────────
         *
         * O app NÃO carrega mais o App ID do Meta embutido. Ele pergunta a
         * configuração ao servidor do MovieFlix em tempo de execução
         * (`GET /api/instagram/config`), o que permite trocar de app no Meta sem
         * recompilar, e manda o `code` do OAuth para o servidor trocar
         * (`POST /api/instagram/exchange`) — assim o App Secret nunca entra no
         * APK.
         *
         * Isto é um ENDEREÇO, não um segredo: precisa ser fixo, porque o app o
         * consulta antes de ter qualquer outra informação.
         */
        val serverUrl = (project.findProperty("serverUrl") as String?)
            ?: "https://movieflix.velixir.run"
        buildConfigField("String", "SERVER_URL", "\"$serverUrl\"")

        /*
         * `META_APP_ID` e `META_APP_SECRET` CONTINUAM existindo como campos, mas
         * vazios por padrão e SEM uso no fluxo de login.
         *
         * Motivo de manter: um APK gerado com `-PmetaAppId=...` por engano não
         * deve passar a usar um valor fixo em paralelo com a configuração do
         * servidor — haveria dois valores possíveis e a divergência seria
         * silenciosa. A fonte da verdade é o servidor, sempre.
         *
         * O App Secret não tem mais campo de build: ele só existe como variável
         * de ambiente do servidor (`META_APP_SECRET`). Embuti-lo num APK era um
         * risco real — qualquer pessoa que descompilasse o app o extrairia — e
         * não é mais necessário, porque a troca de token acontece no servidor.
         */
        buildConfigField("String", "META_APP_ID", "\"\"")

        /*
         * Esquema de RETORNO ao aparelho.
         *
         * ATENÇÃO: isto NÃO é o redirect URI do OAuth. O redirect URI é o
         * callback HTTPS do servidor (`/api/instagram/callback`), porque a Meta
         * recusa esquema customizado no diálogo web (erro 191). Este esquema só
         * serve para o servidor devolver o usuário ao app com o ticket.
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

    /*
     * Coil: carrega a foto de perfil da conta do Instagram no cabeçalho.
     *
     * Sem ele, a alternativa seria baixar o bitmap na mão com OkHttp e decodificar
     * — mais código para o mesmo resultado, e sem cache em disco. O Coil já faz
     * cache, cancelamento ao sair da tela e placeholder.
     */
    implementation("io.coil-kt:coil-compose:2.7.0")

    // Sessão cifrada com chave do Android Keystore (o token é credencial)
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    // Corrotinas: a fila roda em viewModelScope e usa StateFlow.
    // Vem transitivamente pelo lifecycle, mas declarar explicitamente evita
    // que uma atualização de dependência a remova sem aviso.
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
