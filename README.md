# Control TV

App Android para manejar por WiFi o Bluetooth los Chromecast con Google TV de casa (protocolo Android TV Remote v2).
Para instalarla, bajá el archivo `ControlTV-….apk` de esta página. Después se actualiza sola desde acá, preguntando antes.

## Publicar una versión nueva

1. Subí `versionCode` y `versionName` en `AndroidManifest.xml`.
2. `./publicar.sh "Qué cambió"` compila, firma y actualiza `version.json`.
3. Commit y push a `main`. Las apps instaladas la ofrecen al abrirse.

Hacen falta `firma.keystore` y `firma.clave`, que **no van en este repo**: con otra firma, Android rechaza la actualización.
Los paquetes de Ubuntu para compilar están al principio de `build.sh`.

## Código

En `src/com/casa/controltv`: `RemoteConnection` (teclas, puerto 6466), `Pairing` (vinculación, 6467),
`Discovery` y `Lan` (búsqueda en la red), `BtRemote`/`HidReports` (Bluetooth), `RemoteRenderer`/`RemoteView` (control en pantalla),
`Update`/`InstallReceiver` (actualizaciones) y `MainActivity`.

Prueba del protocolo contra un Chromecast simulado: `test/run.sh <carpeta androidtvremote2 de pip>`.
