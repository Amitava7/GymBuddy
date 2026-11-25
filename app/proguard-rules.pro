# The app uses no reflection, so R8 needs no help beyond the entry points it
# finds in the manifest. The Wear OS library brings its own keep rules.
-dontwarn android.**
