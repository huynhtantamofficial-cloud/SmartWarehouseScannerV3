package com.smartwarehouse.scanner.search

import android.content.Context
import java.io.File

enum class CloudProviderType(val label: String) {
    TELEGRAM("Telegram Bot Cloud"),
    GOOGLE_DRIVE("Google Drive API (Sắp mở rộng)")
}

interface CloudStorageProvider {
    val type: CloudProviderType
    fun isReady(ctx: Context): Boolean
    fun uploadOriginalPhoto(ctx: Context, file: File, caption: String): Result<TelegramUploadResult>
    fun uploadBackupArchive(ctx: Context, zipFile: File, caption: String): Result<TelegramUploadResult>
    fun downloadOriginalPhoto(ctx: Context, fileId: String, targetFile: File): Result<File>
    fun deleteRemote(ctx: Context, messageId: Long): Result<Boolean>
}

object TelegramCloudProvider : CloudStorageProvider {
    override val type: CloudProviderType = CloudProviderType.TELEGRAM

    override fun isReady(ctx: Context): Boolean = TelegramConfig.isConfigured(ctx)

    override fun uploadOriginalPhoto(ctx: Context, file: File, caption: String): Result<TelegramUploadResult> =
        TelegramBotClient.sendOriginalImage(TelegramConfig.getBotToken(ctx), TelegramConfig.getChatId(ctx), file, caption)

    override fun uploadBackupArchive(ctx: Context, zipFile: File, caption: String): Result<TelegramUploadResult> =
        TelegramBotClient.sendDocumentFile(TelegramConfig.getBotToken(ctx), TelegramConfig.getChatId(ctx), zipFile, caption, "application/zip")

    override fun downloadOriginalPhoto(ctx: Context, fileId: String, targetFile: File): Result<File> =
        TelegramBotClient.downloadImageByFileId(TelegramConfig.getBotToken(ctx), fileId, targetFile)

    override fun deleteRemote(ctx: Context, messageId: Long): Result<Boolean> =
        TelegramBotClient.deleteMessage(TelegramConfig.getBotToken(ctx), TelegramConfig.getChatId(ctx), messageId)
}

object CloudVaultManager {
    private var activeProvider: CloudStorageProvider = TelegramCloudProvider

    fun currentProvider(): CloudStorageProvider = activeProvider

    fun isConfigured(ctx: Context): Boolean = activeProvider.isReady(ctx)

    fun uploadOriginalPhoto(ctx: Context, file: File, caption: String): Result<TelegramUploadResult> =
        activeProvider.uploadOriginalPhoto(ctx, file, caption)

    fun uploadBackupArchive(ctx: Context, zipFile: File, caption: String): Result<TelegramUploadResult> =
        activeProvider.uploadBackupArchive(ctx, zipFile, caption)

    fun downloadOriginalPhoto(ctx: Context, fileId: String, targetFile: File): Result<File> =
        activeProvider.downloadOriginalPhoto(ctx, fileId, targetFile)

    fun deleteRemote(ctx: Context, messageId: Long): Result<Boolean> =
        activeProvider.deleteRemote(ctx, messageId)
}
