plugins {
    id("gg.ginco.hygradle")
}

version = "1.0.0"

hytale {
    group = "acorn"
    name = "Thankmas Delivery"
    description = "Thankmas Delivery: NPC present deliveries with private chat dialogue"
    mainClass = "acorn.thankmasdelivery.ThankmasDeliveryPlugin"
    author("Acorn")

    bundleDependencies = true
    includesAssetPack = true
    serverVersion = "0.8.0-pre.8"

    depends("Melodic:ThankmasNet", ">=1.0.1")

    depends("Hytale:EntityModule", "*")
    depends("Hytale:InteractionModule", "*")
    depends("Hytale:ProjectileModule", "*")
    depends("Hytale:Weather", "*")
    depends("Hytale:NPC", "*")
}

tasks.named<Jar>("jar") {
    archiveBaseName = "thankmasdelivery"
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-Xlint:deprecation")
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
    maven { url = uri("https://maven.hytale.com/pre-release") }
    maven { url = uri("https://gitlab.melodicalbuild.com/api/v4/projects/72/packages/maven") }
}

dependencies {
    compileOnly("com.hypixel.hytale:Server:0.8.0-pre.8")
    compileOnly("com.melodic:ThankmasNet:1.0.1")
    testImplementation("com.hypixel.hytale:Server:0.8.0-pre.8")
    testImplementation("com.melodic:ThankmasNet:1.0.1")
    testImplementation("org.mockito:mockito-core:5.21.0")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
}

tasks.test {
    useJUnitPlatform()
    systemProperty("java.util.logging.manager", "com.hypixel.hytale.logger.backend.HytaleLogManager")
}
