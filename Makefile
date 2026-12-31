.PHONY: apk debug bundle test install install-debug reinstall
apk:
	./gradlew assembleRelease
	cp app/build/outputs/apk/release/app-release.apk filevibes.apk

debug:
	./gradlew assembleDebug
	cp app/build/outputs/apk/debug/app-debug.apk filevibes-debug.apk

test:
	./gradlew testDebugUnitTest

# Straight onto whatever phone is plugged in. Gradle's installDebug picks a device at random
# when an emulator is also up, so these go through adb with the device named.
#
# adb answers a key mismatch with INSTALL_FAILED_UPDATE_INCOMPATIBLE and nothing else, so the
# targets explain that one cause themselves; any other adb error is shown as is.
define adb_install
out=$$(adb -d install -r $(1) 2>&1); rc=$$?; echo "$$out"; \
if [ $$rc -ne 0 ] && echo "$$out" | grep -q INSTALL_FAILED_UPDATE_INCOMPATIBLE; then \
echo; \
echo "The phone holds a build signed by a different key."; \
echo "This build can't update it. Run: make reinstall (your servers and settings will be lost)."; \
fi; exit $$rc
endef

install:
	./gradlew assembleRelease
	@$(call adb_install,app/build/outputs/apk/release/app-release.apk)

install-debug:
	./gradlew assembleDebug
	@$(call adb_install,app/build/outputs/apk/debug/app-debug.apk)

# The way out of a signature mismatch: uninstall, which drops the saved servers, favorites and
# settings. Files are never touched. Asks first, because there is no undo.
reinstall:
	./gradlew assembleRelease
	@printf 'This uninstalls FileVibes from the phone and DELETES its saved servers, favorites and settings. Type yes to go on: '; \
	read answer; [ "$$answer" = yes ] || { echo "Nothing done."; exit 1; }
	adb -d uninstall com.niconex.filevibes
	adb -d install app/build/outputs/apk/release/app-release.apk

# Play rejects debug-signed uploads, so refuse to build a bundle without the upload key.
# Nothing to bump: the version code is the number of commits.
bundle:
	@test -f keystore.properties || { echo "keystore.properties missing"; exit 1; }
	./gradlew bundleRelease
	cp app/build/outputs/bundle/release/app-release.aab filevibes.aab
