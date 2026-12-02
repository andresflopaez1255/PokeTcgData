# MonPrice 1.0.b382: observaciones estáticas del escáner

Archivo analizado: `MonPrice-1.0.b382.apk`; SHA-256 `67a76ac3b1d21fdcd54cc6dbabc6d0f74eadc74437dbb35930431d3ff8bd07de`.

REA abrió e inventarió el APK: encontró `classes.dex` y `classes2.dex`, y el inventario de entradas no incluye archivos `.tflite`, `.onnx` ni bibliotecas `.so`. Eso solo describe este APK concreto; no demuestra que la app no descargue recursos o que no haya otros APKs complementarios.

La inspección adicional de cadenas de `classes2.dex` con `strings` encontró `ObjectDetectorHelper`, `cardFrameDetected`, `scanCard: frame rect`, `MLOptions(frameDetectionThrottle=200, embeddingThrottle=300, webDetectionThrottle=2000, webDelayForDetection=2000)`, `CardScanInfo(similarityResult=`, `embedding`, `embeddings_index.txt`, `embedder_v3`, `EMBEDDER_V4`, `EMBEDDER_V5`, `TFLITE`, `ONNX`, `Failed to download embedder` y `RecognizePokemon(image=`. Estos nombres y mensajes sugieren detección de región y comparación visual, con rutas o modalidades adicionales, pero no permiten reconstruir el flujo, la configuración activa, el significado de los tiempos ni la extracción de código.

La descompilación Android de REA no estuvo disponible porque falta la ruta al JAR de `jadx-headless-mcp 0.7.1`. No se ejecutó MonPrice ni se verificaron permisos, tráfico o comportamiento de runtime. No extraer ni reutilizar sus modelos, datos ni claves; usar esta información únicamente como guía de investigación. Las observaciones de la aplicación en vivo requieren una sesión controlada y evidencia separada.
