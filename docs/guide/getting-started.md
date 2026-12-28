# Getting started

The SDK is a Kotlin Multiplatform library available for the JVM, Android 4.4 and up, iOS, JavaScript (Kotlin/JS) and
WebAssembly (Kotlin/Wasm). On the JVM, Java 8 or higher is required. Android versions below Android 8 should use
[library desugaring](https://developer.android.com/studio/write/java8-support#library-desugaring).

On the JVM and Android the SDK uses [okhttp](https://square.github.io/okhttp/) as its default HTTP client. On the other
targets it uses a [Ktor](https://ktor.io/) based client (`jellyfin-api-ktor`), which is also available on the JVM and
Android. You can provide your own `ApiClientFactory` through `JellyfinOptions` on any platform.

## Setup

Releases are published to `mavenCentral()`. Make sure to use the correct library depending on your
platform.

![Latest version on Maven Central](https://img.shields.io/maven-central/v/org.jellyfin.sdk/jellyfin-core.svg)

::: code-group

```kotlin [Gradle with Kotlin]
implementation("org.jellyfin.sdk:jellyfin-core:$sdkVersion")
```

```groovy [Gradle with Groovy]
implementation "org.jellyfin.sdk:jellyfin-core:$sdkVersion"
```

```xml [Maven]
<dependency>
  <groupId>org.jellyfin.sdk</groupId>
  <artifactId>jellyfin-core</artifactId>
  <version>$sdkVersion</version>
</dependency>
```

:::

<details>
  <summary>Using SNAPSHOT versions</summary>

When working on new features in your application you might need a build of the SDK targeting the next server version.
For this use case we publish two SNAPSHOT releases: `master-SNAPSHOT` and `openapi-unstable-SNAPSHOT`. To use the
snapshot versions, add the snapshot repository to your build script:
`https://s01.oss.sonatype.org/content/repositories/snapshots/`

An example using Gradle with Kotlin DSL that only allows the `master-SNAPSHOT` version:

  ```kotlin
  repositories {
      maven("https://s01.oss.sonatype.org/content/repositories/snapshots/") {
          content {
              // Only allow SDK snapshots
              includeVersionByRegex("org\\.jellyfin\\.sdk", ".*", "master-SNAPSHOT")
          }
      }
  }
   ```

</details>

## Usage

### Creating a Jellyfin instance

Most functionality of the SDK requires an instance of the Jellyfin class. This class holds
the configuration required to make API calls and platform specific options. The Jellyfin class can
be instantiated using a custom Kotlin DSL:

```kotlin
val jellyfin = createJellyfin {
    clientInfo = ClientInfo(name = "My awesome client!", version = "1.33.7",)

    // Uncomment when using android:
    // context = /* Android Context */
}
```

Make sure to supply the client information if you want to make API calls.

On Android the context is only used to create the default device information (see `androidDevice`). It is required
when `deviceInfo` is not set, and optional otherwise. This allows creating the Jellyfin instance from shared
(multiplatform) code without an Android context:

```kotlin
// In commonMain
val jellyfin = createJellyfin {
    clientInfo = ClientInfo(name = "My awesome client!", version = "1.33.7")
    deviceInfo = DeviceInfo(id = deviceId, name = deviceName)
}
```

All options in `createJellyfin` (`clientInfo`, `deviceInfo`, `apiClientFactory`, `socketConnectionFactory` and
`minimumServerVersion`) can be set from common code. Platform specific options, like `context` on Android, are only
available in platform code.

### Creating an API instance

API calls require an API instance. This can be done with the createApi function. It requires a
server address. The client and device information are set automatically but can be changed. All
properties can be changed later in the API instance.

```kotlin
val api = jellyfin.createApi(
    baseUrl = "https://demo.jellyfin.org/stable/",
    // Optional options:
    // accessToken = "access token or api key"
    // clientInfo = ClientInfo(), // defaults to parent info
    // deviceInfo = DeviceInfo(), // defaults to parent info
    // httpClientOptions = HttpClientOptions() // allows setting additional options
)
```

### Authenticating a user

All API operations are grouped. To make use of an operation you need to first get the group from your ApiClient
instance. All groups are defined as extension functions, and you can alternatively construct the API instances
manually. See the [authentication guide](./authentication.md) for more ways to sign in, like Quick Connect.

```kotlin
val authenticationApi = api.authenticationApi

try {
    val authenticationResult by authenticationApi.authenticateUserByName(
        username = "demo", 
        password = "",
    )
    
    // Use access token in api instance
    api.update(accessToken = authenticationResult.accessToken)
    
    // Print session information
    println(authenticationResult.sessionInfo)
} catch(err: ApiClientException) {
    // Catch exceptions
    println("Something went wrong! ${err.message}")
}
```

### Sharing a Ktor client

The `jellyfin-api-ktor` module contains a multiplatform `ApiClientFactory` based on [Ktor](https://ktor.io/). It is
the default on iOS and web targets, and can be used on the JVM and Android too, to have a single HTTP stack on every
platform. Add the dependency and pass a `KtorClientFactory` to the Jellyfin instance:

```kotlin
implementation("org.jellyfin.sdk:jellyfin-api-ktor:$sdkVersion")
```

All API clients created from one `KtorClientFactory` share the same Ktor `HttpClient`, and therefore one engine and
connection pool. The access token and device information are stored per API client and sent as headers with each
request. A factory can be created in multiple ways:

```kotlin
// The default engine for the platform: CIO on the JVM, OkHttp on Android, Darwin on Apple and Js on web targets
val factory = KtorClientFactory()

// An explicit engine, optionally with engine configuration
val factory = KtorClientFactory(OkHttp) {
    engine {
        config { retryOnConnectionFailure(true) }
    }
}

// A pre-built HttpClient, for example one shared with the rest of the application or a MockEngine in tests
val factory = KtorClientFactory(httpClient)
```

Use the factory both as API client and socket connection factory:

```kotlin
// In commonMain
val httpClient = HttpClient(engine) {
    // Required to apply the timeouts from HttpClientOptions
    install(HttpTimeout)
    // Required for WebSockets
    install(WebSockets)
}
val clientFactory = KtorClientFactory(httpClient)

val jellyfin = createJellyfin {
    clientInfo = ClientInfo(name = "My awesome client!", version = "1.33.7")
    apiClientFactory = clientFactory
    socketConnectionFactory = clientFactory
}

// One API client per signed in user, each with its own device ID and access token
val api = jellyfin.createApi(
    baseUrl = "https://demo.jellyfin.org/stable/",
    accessToken = session.accessToken,
    deviceInfo = DeviceInfo(id = session.deviceId, name = "My device"),
)
```

Some things to keep in mind when supplying your own `HttpClient`:

- Install the `HttpTimeout` plugin to apply the timeouts from `HttpClientOptions` per request. Without it the timeouts
  are ignored.
- Install the `WebSockets` plugin to use `api.webSocket`.
- The `followRedirects` option from `HttpClientOptions` can not be set per request in Ktor, the setting of the supplied
  client is used instead. Clients built by the factory itself honor the option.
- The SDK never closes a supplied `HttpClient` or engine. Close it yourself when it is no longer used. Clients built by
  the factory are closed with `factory.close()`.

### WebSockets

Jellyfin uses WebSockets to communicate events like library changes and activities. This API can be
used with the SocketApi.

```kotlin
api.webSocket.subscribeAll().collect { message ->
	println(message)
}
```

### Server discovery

The server discovery feature can be used to find servers on the local network, normalize inputted
server addresses and to determine the best server to use from a list of addresses.

```kotlin
// Discover servers on the local network
jellyfin.discovery.discoverLocalServers().collect {
    println("Server ${it.name} was found at address ${it.address}")
}

// Get all candidates for a given input
val candidates = jellyfin.discovery.getAddressCandidates("demo.jellyfin.org/stable")

// Get a flow of potential servers to connect to
val recommended = jellyfin.discovery.getRecommendedServers(candidates, RecommendedServerInfoScore.GOOD)
```

## Projects using the SDK

### Official Jellyfin clients

- [Jellyfin for Android](https://github.com/jellyfin/jellyfin-android) is the official Android client for phones and
  tablets.
- [Jellyfin for Android TV](https://github.com/jellyfin/jellyfin-androidtv) is the official Android TV client for
  Android TV, Nvidia Shield, Amazon Fire TV and Google TV.

### Third party clients

- [Findroid](https://github.com/jarnedemeulemeester/findroid) provides a native user interface to browse and play movies
  and series.
- [Homedia](https://github.com/valmnt/homedia) provides a native user interface for Android TV using Jetpack Compose.

_Want to add your project? We'd love to know about it, please open a pull request to add it!_
