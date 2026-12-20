package com.willian.netbloq.update

import androidx.core.content.FileProvider

/**
 * FileProvider próprio para entregar o APK baixado ao instalador do Android.
 * Subclasse vazia de propósito: assim não conflita com nenhum outro provider.
 */
class UpdateFileProvider : FileProvider()
