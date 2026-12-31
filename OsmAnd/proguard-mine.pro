# Private fork: rules on top of upstream's proguard-rules.pro, added by mine.gradle. See FORK.md.

# The new map engine's log names the layers of OsmAnd that a movement of the map cost most ("a frame of that
# took"): by their class names, which are kept for that. Their members are renamed as ever.
-keepnames class * extends net.osmand.plus.views.layers.base.OsmandMapLayer

# Tor's library finds the functions and the fields of this class by their names.
-keep class org.torproject.jni.TorService { *; }
