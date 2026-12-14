# R8 rules for Wrist Store.
#
# Nothing extra is needed right now:
# - AndroidX, Compose and kotlinx.coroutines ship their own consumer rules
#   (including the ViewModel constructors used by viewModels()).
# - The app parses JSON by hand with org.json (part of Android), no reflection.
#
# If a release build crashes but debug works, a class is being removed or renamed:
# add a -keep rule here and check app/build/outputs/mapping/release/mapping.txt.
