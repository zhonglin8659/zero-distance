package com.zerodistance.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.zerodistance.core.data.ApiClient
import com.zerodistance.core.data.SessionStore

class ZeroDistanceApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        instance = this
        SessionStore.init(this)
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .diskCache(null) // 关闭图片磁盘缓存，避免图片明文落盘
            .okHttpClient(ApiClient.imageClient { SessionStore.authHeader() })
            .crossfade(true)
            .build()

    companion object {
        lateinit var instance: ZeroDistanceApp
            private set
    }
}
