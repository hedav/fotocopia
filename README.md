# Fotocopia

Escáner de documentos para Android, minimalista y sin anuncios. Sin cuentas ni internet: todo se procesa en el teléfono.

- Importa varias fotos a la vez (o compártelas desde la galería) y cada una se recorta sola a la hoja, con corrección de perspectiva.
- Filtro que simula un escáner de cama plana: **Color** o **B/N**, sin sombras ni tinte, con papel blanco.
- Cámara con detección de la hoja en vivo y ajuste manual de esquinas.
- Exporta a **PDF** (Carta o A4), a color o en blanco y negro.

## Descargar

[Última versión (APK)](https://github.com/hedav/fotocopia/releases/latest/download/fotocopia.apk)

Para instalarlo, Android pide permitir "instalar apps de origen desconocido".

## Compilar

```sh
./gradlew assembleDebug
```

Kotlin, Jetpack Compose, CameraX, Room y OpenCV. Requiere Android 8.0 o superior.
