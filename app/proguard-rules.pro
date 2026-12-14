# App-level R8 rules. Libraries ship their own consumer rules (kotlinx.serialization, Retrofit, OkHttp, Room).
# Keep this file minimal; every rule needs a comment saying why (docs/spec/performance.md).

# Retrofit service interfaces are created by reflection; keep generic signatures of suspend functions.
-keepattributes Signature, InnerClasses, EnclosingMethod, RuntimeVisibleAnnotations, AnnotationDefault
