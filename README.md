# HardwarePulse

Aplicación Android nativa, ligera y offline. No integra cuentas, anuncios, telemetría ni permiso de Internet. Las lecturas se mantienen en primer plano; los sensores se desregistran al salir de su pantalla y el registro de batería solo corre mientras la app está visible.

## Estructura

```text
HardwarePulse/
|-- settings.gradle.kts
|-- build.gradle.kts
|-- gradle.properties
|-- gradlew.bat
|-- gradle/wrapper/
    |-- gradle-wrapper.jar
    |-- gradle-wrapper.properties
|-- app/
    |-- build.gradle.kts
    |-- src/main/AndroidManifest.xml
    |-- src/main/res/values/styles.xml
    |-- src/main/res/values-night/styles.xml
    |-- src/main/res/values-v27/styles.xml
    |-- src/main/res/values-night-v27/styles.xml
    |-- src/main/res/drawable/ic_launcher_foreground.xml
    |-- src/main/res/mipmap-anydpi-v26/ic_launcher.xml
    |-- src/main/java/com/hardwarepulse/
        |-- MainActivity.kt
        |-- HardwareReaders.kt
        |-- BatteryGaugeView.kt
        |-- Sensor3DView.kt
        |-- BatteryHistoryView.kt
        |-- LinkCleaner.kt
```

El panel de batería incluye alertas sencillas por temperatura/nivel, salud porcentual y ciclos cuando el fabricante expone esos datos, y permite copiar un resumen. Sistema añade barras de uso de RAM/almacenamiento y exportación del informe; Sensores permite filtrar por nombre o fabricante y muestra un cubo 3D orientado por el giroscopio o la rotación fusionada. La orientación se centra al entrar y se puede recentrar tocando el cubo.

## Compilar y probar

1. Instala Android Studio con JDK 17 y Android SDK Platform 35.
2. Abre `HardwarePulse` en Android Studio y espera a que Gradle sincronice los plugins.
3. En Windows, también puedes compilar con `.\gradlew.bat :app:assembleDebug`.
4. Conecta un dispositivo Android 8.0 (API 26) o posterior, o inicia un emulador; pulsa **Run** o ejecuta `.\gradlew.bat :app:installDebug`.
5. El permiso de cámara solo se solicita al probar la linterna.

La app usa el plugin Android Gradle 8.7.3 y Kotlin 2.0.21. No necesita dependencias de terceros en tiempo de ejecución.

## Límites de Android

- Corriente, frecuencia y algunos sensores solo aparecen si el fabricante los expone; la rapidez de carga se clasifica como estimación de la corriente observada.
- Android no permite a una app ordinaria leer el uso global fiable de CPU; por eso se indica como no disponible.
- La prueba de audio emite un tono breve, la de vibración un pulso, y la pantalla cambia entre negro, blanco, rojo, verde y azul tocándola.
- Al compartir se limpia el primer URL HTTP(S) del texto; los parámetros UTM y los identificadores comunes de clic se eliminan antes de copiar.

## Esta app esta en fase beta y se ha utilizado IA durante el desarrollo
