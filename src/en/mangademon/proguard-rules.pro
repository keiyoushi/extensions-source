# Called by name from apps that show comments
-keepclassmembers class * extends keiyoushi.source.KeiSource {
    public java.lang.String getCommentFeeds();
    public java.lang.Object getComments(java.lang.String, kotlin.coroutines.Continuation);
}
