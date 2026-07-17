This is a Kotlin Multiplatform project targeting Android, iOS, Web, Desktop (JVM), Server.

* [/app/iosApp](./app/iosApp/iosApp) contains an iOS application. Even if you’re sharing your UI with Compose Multiplatform,
  you need this entry point for your iOS app. This is also where you should add SwiftUI code for your project.

* [/app/sharedLogic](./app/sharedLogic/src) is for the code that will be shared between app targets in the project.
  The most important subfolder is [commonMain](./app/sharedLogic/src/commonMain/kotlin). If preferred, you
  can add code to the platform-specific folders here too.

* [/app/sharedUI](./app/sharedUI/src) is for code that will be shared across your Compose Multiplatform applications.
  It contains several subfolders:
  - [commonMain](./app/sharedUI/src/commonMain/kotlin) is for code that’s common for all targets.
  - Other folders are for Kotlin code that will be compiled for only the platform indicated in the folder name.
    For example, if you want to use Apple’s CoreCrypto for the iOS part of your Kotlin app,
    the [iosMain](./app/sharedUI/src/iosMain/kotlin) folder would be the right place for such calls.
    Similarly, if you want to edit the Desktop (JVM) specific part, the [jvmMain](./app/sharedUI/src/jvmMain/kotlin)
    folder is the appropriate location.

* [/app/webApp](./app/webApp) contains an independent React/Vite client that follows the versioned
  server contract. Native/Compose clients consume [sharedLogic](./app/sharedLogic); React does not
  depend on a generated Kotlin/JS package.

* [/core](./core/src) is for the code that will be shared between all targets in the project.
  The most important subfolder is [commonMain](./core/src/commonMain/kotlin). If preferred, you
  can add code to the platform-specific folders here too.

* [/server](./server/src/main/kotlin) is for the Ktor server application.

### Running the apps

Use the run configurations provided by the run widget in your IDE's toolbar. You can also use these commands and options:

Start the local service dependencies before running the server:

```shell
cp .env.example .env
docker compose up -d
./gradlew :server:run
```

The API listens on `http://localhost:8081`, the REST and realtime contracts are available at
`http://localhost:8081/openapi/v1.yaml` and `http://localhost:8081/schema/realtime-v1.json`,
and the readiness check is `http://localhost:8081/health/ready`. Development emails are delivered to Mailpit at
`http://localhost:8025`. The React development server remains on `http://localhost:8080`.

Local defaults use `APP_ENV=development`. A production deployment must set
`APP_ENV=production`; the server then refuses insecure/default secrets, non-HTTPS web origins,
non-TLS email/TURN boundaries, an unprotected metrics endpoint, or an unconfigured push gateway.

The production server image is built from source with pinned Java 21 JDK/JRE base-image digests:

```shell
docker build --file server/Dockerfile --tag bincang-server:1.0.0 .
docker build --file app/webApp/Dockerfile --tag bincang-web:1.0.0 .
```

Run `npm run verify:server-image` for the complete local release smoke. It creates an isolated
PostgreSQL role/database and Redis namespace, starts the image with production validation, a read-only
root filesystem, UID/GID `10001`, no Linux capabilities, and protected metrics, then removes every
temporary resource. See `docs/obsidian/Platform/Deployment.md` for the required production topology
and secret boundaries.

The web image serves hashed React assets through non-root Nginx on port `8080`. By default the
production bundle uses the page origin for HTTP and WebSocket API requests, so the edge should route
`/v1` and the web origin to the backend and web image respectively. For a separate same-site API,
build with `--build-arg VITE_API_URL=https://api.example.com` and align `ALLOWED_ORIGINS`/cookie policy.

Run `npm run verify:release-stack` to exercise both images behind the repository's HTTPS edge
template. The cleanup-safe smoke uses an ephemeral self-signed certificate and validates SPA deep
links, HSTS/CSP, the configured CORS origin, Secure/HttpOnly/SameSite refresh cookies, cookie-based
rotation, and WSS upgrades. Production certificates and secrets are never embedded in the source image.

- Android app: `./gradlew :app:androidApp:assembleDebug`
- Desktop app:
  - Hot reload: `./gradlew :app:desktopApp:hotRun --auto`
  - Standard run: `./gradlew :app:desktopApp:run`
- Server: `./gradlew :server:run` (requires local PostgreSQL from Docker Compose)
- Web app:
  1. Install [Node.js](https://nodejs.org/en/download) (which includes `npm`)
  2. Build and run the web application:
     ```shell
     npm ci
     npm run build
     npm run start
     ```
- iOS app: install the pinned native WebRTC dependency and open the generated workspace, not the project file:
  ```shell
  pod install --project-directory=app/iosApp
  open app/iosApp/iosApp.xcworkspace
  ```
  This checkout's Kotlin 2.4/Compose 1.11 toolchain requires Xcode 26.4 for the final app link; Kotlin and framework compilation can still be checked independently with Gradle.

### Running tests

Use the run button in your IDE's editor gutter, or run tests using Gradle tasks:

- Android tests: `./gradlew :app:sharedUI:testAndroidHostTest :app:sharedLogic:testAndroidHostTest`
- Desktop tests: `./gradlew :app:sharedUI:jvmTest :app:sharedLogic:jvmTest`
- Server tests: `./gradlew :server:test`
- Shared-logic browser tests: `./gradlew :app:sharedLogic:jsBrowserTest`
- iOS tests: `./gradlew :app:sharedUI:iosSimulatorArm64Test :app:sharedLogic:iosSimulatorArm64Test`
- Generated OpenAPI TypeScript consumer: `npm run verify:openapi-client`
- Hardened production server image: `npm run verify:server-image`
- Hardened production web image: `npm run verify:web-image`
- Same-origin HTTPS release stack: `npm run verify:release-stack`
- Local PostgreSQL backup/restore drill: `./scripts/verify-local-backup.sh`
- Isolated PostgreSQL/Redis load drill: `npm run verify:load`

The load drill creates a temporary database, uses Redis database 15, starts two real server fat-JAR
replicas on ports `8093` and `8094`, and distributes concurrent chat traffic across them. It verifies
idempotency, history, aggregate process-local metrics, and realtime delivery from a write on replica 1
to a socket on replica 2, enforces a configurable p95 threshold, and removes all temporary state. It
requires Java 21; the script discovers the Gradle Java 21 toolchain automatically or accepts
`LOAD_JAVA_HOME`.

---

Learn more about [Kotlin Multiplatform](https://www.jetbrains.com/help/kotlin-multiplatform-dev/get-started.html)…
