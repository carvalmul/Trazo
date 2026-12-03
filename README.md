# Trazo! 🎨

Juego multijugador de dibujo simultáneo contra una red neuronal real: DoodleNet (ml5.js / TensorFlow.js). Proyecto independiente de Debio.

## Requisitos

- Java 21, conexión a Internet para descargar Maven, dependencias, ml5.js y los pesos de DoodleNet.
- PostgreSQL 17 o compatible. Puedes usar Docker Compose o instalar PostgreSQL directamente.
- Navegador moderno (Chrome/Firefox), ratón o pantalla táctil.

## 1. Arrancar en local (Linux / VS Code)

Abre la carpeta **Trazo** en VS Code. No abras index.html mediante Live Server: Spring sirve el frontend y el WebSocket desde el mismo puerto.

Con Docker:

```bash
docker compose up -d --wait
cp .env.example .env
chmod +x mvnw
./mvnw clean test
./mvnw spring-boot:run
```

Sin Docker, si PostgreSQL está instalado (ejemplo en Ubuntu):

```bash
sudo systemctl start postgresql
sudo -u postgres psql
```

Dentro de psql, si no existen ya ese usuario y base:

```sql
CREATE USER trazo WITH PASSWORD 'trazo_local';
CREATE DATABASE trazo OWNER trazo;
\q
```

Después ejecuta desde la carpeta Trazo:

```bash
cp .env.example .env
chmod +x mvnw
./mvnw clean test
./mvnw spring-boot:run
```

Abre <http://localhost:8080>. Si tienes Debio arrancado en el puerto 8080, detén Debio o arranca Trazo con `PORT=8081 ./mvnw spring-boot:run` y abre localhost:8081. Si PostgreSQL está en otro puerto modifica `.env`.

Maven Wrapper descarga Maven la primera vez. Si ya tienes Maven instalado, `mvn clean test` y `mvn spring-boot:run` son equivalentes. En Windows usa `mvnw.cmd`.

## 2. Cómo jugar / probar con dos personas

1. Abre localhost:8080 en dos ventanas independientes (normal e incógnito, o dos navegadores). Cada pestaña tiene un invitado por sessionStorage; duplicar una pestaña puede copiar la sesión, mejor usar incógnito. Cada invitado tiene un token aleatorio, no contraseña. PostgreSQL guarda únicamente su hash.
2. Elige nombre y avatar. Espera a que aparezca «IA preparada». Se descarga el modelo una vez por navegador; no se llama a una API de IA de pago.
3. Crea una sala pública o privada. Elige dificultad, segundos, rondas y máximo de jugadores. Comparte el código con el segundo jugador. Las salas públicas en espera también aparecen en el listado.
4. El segundo jugador pulsa «Estoy listo»; el anfitrión inicia. También se puede jugar solo para practicar.
5. Tras una cuenta atrás de 2,5 s, ambos dibujan la misma palabra secreta. La IA analiza el lienzo cuando ha cambiado, cada ~650 ms como máximo, sin análisis solapados. No recibe la palabra objetivo. El servidor compara su predicción principal con el objetivo y exige confianza >= 0,45. Este umbral es inicial, ajustable en `Rules.java`.
6. Si acierta, ese jugador deja de dibujar. Puntos = redondeo de 1000 − 900 × tiempo empleado / tiempo total, mínimo 100 si acierta antes del límite. Sin acierto: 0. El tiempo es el de recepción en el servidor (incluye latencia de inferencia/red).
7. Si todos terminan o vence el plazo, se guardan los dibujos, los puntos y las predicciones. Se reproducen secuencialmente a velocidad ×4, con una pausa final por dibujo, para que todos vean cada repetición. No se graba vídeo ni audio; se reproducen los trazos y las predicciones con sus tiempos.
8. Sale la clasificación acumulada. Todos deben pulsar «Continuar» para avanzar. Tras la última ronda aparece la clasificación final. Si hay empate, comparten posición.
9. Vuelve a inicio y consulta «Mis partidas». Los resultados se guardan en PostgreSQL; el acceso al historial está asociado al token de invitado guardado en sessionStorage.

Prueba también: sala privada no visible en listado, código inexistente, sala llena, salida del anfitrión (otro jugador hereda el rol), desconexión (30 segundos de margen), tiempo agotado sin acierto, borrar lienzo, móvil, y siguiente ronda solo cuando todos confirman.

Para jugar desde otro dispositivo de la misma red, si la red y firewall lo permiten, abre `http://IP_LOCAL_DEL_PC:8080` en el otro dispositivo. Para amigos en redes distintas, despliega el servidor por HTTPS.

## 3. PostgreSQL

`schema.sql` crea las tablas si no existen. `jugador`, `partida`, `participante`, `ronda`, `dibujo`. Relación N:M de jugadores y partidas mediante participante; cada ronda tiene un dibujo por jugador. `dibujo.eventos` es JSONB con segmentos, borrados y predicciones, incluyendo tiempos relativos. Una transacción guarda cada ronda y suma los puntos. Consultas SQL parametrizadas con Spring JDBC, no Hibernate. No se almacenan imágenes ni grabaciones de audio.

Ejemplo de comprobación:

```sql
SELECT nombre, estado, creada FROM partida ORDER BY creada DESC;
SELECT palabra, puntos, acierto_ms, jsonb_array_length(eventos) FROM dibujo;
```

No se borra la base al reiniciar. Las salas activas se mantienen en memoria y se marcan ABANDONADA al reiniciar; las rondas guardadas permanecen. No hay recuperación de partidas activas después de reiniciar el servidor. El historial se puede recuperar después de reiniciar el servidor si la pestaña conserva su token; si se cierra la sesión del navegador y se pierde el token, no hay recuperación de cuenta.

## 4. Estructura

```
Trazo/
  pom.xml                         dependencias Maven
  mvnw / mvnw.cmd / .mvn/          Maven Wrapper
  compose.yaml                    PostgreSQL local
  Dockerfile                      imagen del servidor
  .env.example                    configuración (copiar a .env)
  src/main/java/com/trazo/game/
    TrazoApplication.java         arranque
    WebConfig.java                configuración WebSocket
    GameServer.java               salas, reglas de ronda, sincronización
    Rules.java                    puntuación y aciertos
    Store.java                    persistencia SQL
  src/main/resources/
    application.properties
    schema.sql
    static/                       frontend completo
      index.html, style.css, app.js, config.js, words.json, icon.svg
  src/test/java/com/trazo/game/     JUnit y Mockito
```

## 5. Git y despliegue

Crea un repositorio nuevo en GitHub (no uses el de Debio). Desde Trazo:

```bash
git init -b master
git add .
git status
git commit -m "Initial Trazo multiplayer AI drawing game"
git remote add origin https://github.com/TU_USUARIO/TU_REPOSITORIO.git
git push -u origin master
```

**Producción:** recomendamos desplegar frontend y backend juntos en Cloud Run para que `/ws` funcione directamente (Vercel no es necesario). El frontend no tiene compilación. Crea una base `trazo` y un usuario exclusivo para ella en tu Cloud SQL; no reutilices las tablas ni credenciales de Debio. No ejecutes el SQL local sobre la base de Debio.

Configura un servicio Cloud Run independiente con el Dockerfile incluido. Variables `TRAZO_DB_URL`, `TRAZO_DB_USER` y secreto `TRAZO_DB_PASSWORD`; para Cloud SQL mediante conector Java:

```
jdbc:postgresql:///trazo?cloudSqlInstance=PROYECTO:REGION:INSTANCIA&socketFactory=com.google.cloud.sql.postgres.SocketFactory&cloudSqlRefreshStrategy=lazy
```

La cuenta de servicio necesita permisos `roles/cloudsql.client` y acceso al secreto de contraseña. El usuario PostgreSQL necesita crear las tablas en su base. Sustituye todos los marcadores por tus datos. Configura **máximo 1 instancia**, timeout de solicitud 3600 s, concurrencia suficiente para los WebSockets (por ejemplo 80), y acceso público si quieres que entren amigos sin cuenta de Google. Cloud Run puede cobrar por infraestructura; la inferencia DoodleNet no tiene coste por consulta. Las conexiones WebSocket pueden reconectarse por timeout, pero un reinicio de la instancia pierde salas activas. No usar varias instancias sin rediseñar el estado de sala.

Una vez configurados Cloud SQL, cuenta y secreto, desde la raíz:

```bash
gcloud run deploy trazo --source . --project TU_PROYECTO --region TU_REGION \
  --service-account TU_CUENTA_DE_SERVICIO --set-env-vars 'TRAZO_DB_URL=TU_JDBC_URL,TRAZO_DB_USER=trazo' \
  --set-secrets TRAZO_DB_PASSWORD=TU_SECRETO:latest --max-instances 1 \
  --timeout 3600 --concurrency 80 --allow-unauthenticated
```

Si prefieres Vercel, copia `src/main/resources/static/` a un repositorio estático separado; cambia `config.js` a `window.TRAZO_WS = 'wss://TU_BACKEND.run.app/ws'` y en Cloud Run establece `TRAZO_ALLOWED_ORIGIN=https://TU_FRONTEND.vercel.app`. El navegador se conecta directamente al backend, no por una reescritura Vercel. No añadas `*` a los orígenes permitidos.

## 6. IA real y límites

- ml5.js **0.12.2** se carga desde un CDN; DoodleNet descarga sus pesos desde el CDN que utiliza ml5. Si Internet está bloqueado, se muestra un error y no se inicia la partida. No hay respuestas aleatorias simuladas ni API key.
- El juego utiliza 90 categorías del modelo, traducidas al español y distribuidas en tres dificultades. Las demás predicciones pueden aparecer en inglés. No se asume que el modelo acierte todos los dibujos. Las dificultades y el umbral son configuraciones iniciales que deben probarse con personas reales.
- El navegador realiza la inferencia. El servidor valida identidad, ronda, tiempo, formato y etiqueta objetivo, pero **no puede comprobar que la predicción enviada provenga realmente del modelo**. Es adecuado para partidas de confianza; un jugador que manipule el cliente puede hacer trampas. Para competición seria se necesita inferencia verificable del lado servidor.
- Sin registro de cuenta ni autenticación por contraseña; no hay ranking global, chat ni moderación. No publicar datos sensibles. Las salas privadas son accesibles a quien conoce el código. Los nombres, dibujos y puntuaciones se guardan en la base. Antes de abrirlo al público, añade política de privacidad, retención y protección frente a abuso.
- No se redistribuyen pesos del modelo. Antes de uso público/comercial revisa la licencia del modelo y las condiciones del CDN. Fuentes: https://github.com/yining1023/doodleNet ; https://github.com/ml5js/ml5-library ; https://github.com/ml5js/ml5-data-and-models ; https://github.com/googlecreativelab/quickdraw-dataset .

## 7. Validación

Incluye 12 pruebas JUnit (6 de reglas y 6 del protocolo/salas con Store simulado). Las pruebas no requieren PostgreSQL; para comprobar persistencia real, ejecuta el juego contra PostgreSQL y completa una partida. No se han ejecutado los tests Maven en el entorno de generación porque no puede descargar Maven/dependencias. Tampoco se ha probado el modelo real sin acceso al CDN. Haz `./mvnw clean test` antes del despliegue.
