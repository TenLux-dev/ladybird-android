/**
 * Copyright (c) 2023, Andrew Kaster <akaster@serenityos.org>
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.content.Context
import android.content.Intent
import android.os.Message
import android.util.Log

open class WebContentService : LadybirdServiceBase("WebContentService") {
    override fun handleServiceSpecificMessage(msg: Message): Boolean {
        return false
    }

    init {
        nativeInit();
    }

    private fun bindRequestServer(ipcFd: Int)
    {
        val connector = LadybirdServiceConnection(this@WebContentService.applicationContext, ipcFd, resourceDir)
        connector.onDisconnect = {
            // FIXME: Notify impl that service is dead and might need restarted
            Log.e(TAG, "RequestServer Died! :(")
        }
        // FIXME: Unbind this at some point maybe
        applicationContext.bindService(
            Intent(applicationContext, RequestServerService::class.java),
            connector,
            Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT
        )
    }

    private fun bindImageDecoder(ipcFd: Int)
    {
        val connector = LadybirdServiceConnection(this@WebContentService.applicationContext, ipcFd, resourceDir)
        connector.onDisconnect = {
            // FIXME: Notify impl that service is dead and might need restarted
            Log.e(TAG, "ImageDecoder Died! :(")
        }
        // FIXME: Unbind this at some point maybe
        applicationContext.bindService(
            Intent(applicationContext, ImageDecoderService::class.java),
            connector,
            Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT
        )
    }

    external fun nativeInit()

    companion object {
        init {
            System.loadLibrary("webcontentservice")
        }
    }
}


// 0.2.7 (изоляция-1): дополнительные WebContent-процессы для per-origin site isolation.
// Каждый класс объявлен в манифесте со своим android:process, поэтому новый WebContent-хелпер
// получает отдельный OS-процесс (а не повторное подключение к уже живому :WebContent).
class WebContentServiceAlt1 : WebContentService()

class WebContentServiceAlt2 : WebContentService()

class WebContentServiceAlt3 : WebContentService()

class WebContentServiceAlt4 : WebContentService()

class WebContentServiceAlt5 : WebContentService()

class WebContentServiceAlt6 : WebContentService()

class WebContentServiceAlt7 : WebContentService()

class WebContentServiceAlt8 : WebContentService()

class WebContentServiceAlt9 : WebContentService()

class WebContentServiceAlt10 : WebContentService()

class WebContentServiceAlt11 : WebContentService()

class WebContentServiceAlt12 : WebContentService()

class WebContentServiceAlt13 : WebContentService()

class WebContentServiceAlt14 : WebContentService()

class WebContentServiceAlt15 : WebContentService()
