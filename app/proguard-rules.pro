# Bible Verse Poster Studio - Release R8 / ProGuard Configuration
#
# Audited dependencies & components:
# - Room (PosterDatabase + KSP-generated *_Impl): Covered by room-runtime consumer rules
#   (-keep class * extends androidx.room.RoomDatabase { void <init>(); }).
# - Serialization: Uses org.json.* and Moshi streaming JsonReader (no reflection adapters).
# - ViewModels & DI: Manual AppContainer + explicit ViewModelProvider.Factory constructors.
# - Navigation: Explicit route strings + NavType arguments (no @Serializable route reflection).
# - Manifest components: MainActivity, BibleVersePosterApplication, and FileProvider are kept
#   by AAPT2-generated manifest keep rules.
# - Resource shrinking: All drawables, fonts, mipmaps, and XML configs (file_paths.xml,
#   backup_rules.xml, data_extraction_rules.xml) are statically referenced.
# - Stock Proxy: Uses BuildConfig.CLOUDFLARE_STOCK_PROXY_BASE_URL and OkHttp/Moshi streaming;
#   no Firebase or third-party stock SDK reflection is used in the stock-image pipeline.

# Preserve line numbers for release crash deobfuscation via R8 mapping while hiding local paths.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
