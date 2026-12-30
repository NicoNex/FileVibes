# Signing, and why updates install in place

Android updates an app only when the new APK has the same package name, the same signing certificate and a
`versionCode` that is not lower. Every FileVibes build from GitHub meets all three:

- one key signs them all, kept in this repository's secrets;
- `versionCode` is the number of commits, so each push to `main` raises it.

Your saved servers and settings survive the update. A copy built on your own machine has another certificate (your
debug key, unless you set one up), so moving between the two needs an uninstall.

## Setting up the key

```sh
keytool -genkeypair -keystore filevibes-release.jks -storetype PKCS12 -alias filevibes -keyalg RSA -keysize 4096 -validity 20000
base64 < filevibes-release.jks | tr -d '\n' > filevibes-release.jks.base64
```

Four repository secrets, under **Settings → Secrets and variables → Actions**:

| Secret | Value |
|---|---|
| `SIGNING_KEYSTORE_BASE64` | the contents of `filevibes-release.jks.base64` |
| `SIGNING_STORE_PASSWORD` | the keystore password |
| `SIGNING_KEY_ALIAS` | `filevibes` |
| `SIGNING_KEY_PASSWORD` | the key password |

The workflow writes them to `keystore.properties`, which `app/build.gradle.kts` reads, and deletes it after the build.
Without them the run fails: a build signed with a throwaway key could never be updated.

To sign locally with the same key, write `keystore.properties` in the root of the project. Git ignores it:

```properties
storeFile=/path/to/filevibes-release.jks
storePassword=…
keyAlias=filevibes
keyPassword=…
```

**Back up the `.jks` file and its password.** With either lost, no installed copy can be updated again.

## Reading the certificate

The release notes of each build carry its fingerprint. To read it from an APK:

```sh
$ANDROID_HOME/build-tools/*/apksigner verify --print-certs filevibes.apk
```
