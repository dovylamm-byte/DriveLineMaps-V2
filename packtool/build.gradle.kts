// Runs on GitHub's build server (not on the head unit): turns an OpenStreetMap .osm.pbf into the
// route.bin + search data the app uses, with exactly the same code the app uses on the unit.
plugins {
    id("org.jetbrains.kotlin.jvm")
    application
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

sourceSets {
    main {
        kotlin.srcDir("../app/src/main/java/com/dovy/carlauncher/data/osm")
    }
}

application {
    mainClass.set("PackToolKt")
    applicationDefaultJvmArgs = listOf("-Xmx6g")
}
