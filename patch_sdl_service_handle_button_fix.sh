sed -i '/\/\/ 3. Tertiary: MediaSessionManager search/,$d' app/src/main/java/com/example/focussync/SdlService.kt

cat << 'INNER_EOF' >> app/src/main/java/com/example/focussync/SdlService.kt
        // 2, 3, 4 Fallbacks are handled in MediaListenerService via Broadcast
        if (!handled) {
            val intent = Intent("com.example.focussync.ACTION_MEDIA_COMMAND")
            intent.putExtra("COMMAND", command)
            intent.setPackage(packageName)
            sendBroadcast(intent)
        }
    }
}
INNER_EOF
