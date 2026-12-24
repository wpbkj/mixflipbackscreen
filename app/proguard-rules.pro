# Project-specific R8 rules.
#
# The app does not use reflection on its own classes. AndroidX Compose and
# Miuix ship their own consumer rules, and manifest components are kept
# automatically by AGP / AAPT. Keep line numbers so release stack traces can
# be deobfuscated with build/outputs/mapping/release/mapping.txt, while still
# allowing R8 to rename classes, fields and methods.
-keepattributes LineNumberTable,SourceFile
-renamesourcefileattribute SourceFile
