package com.zerodistance.admin

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.zerodistance.admin.data.AdminSessionStore
import com.zerodistance.core.data.ApiClient
import com.zerodistance.core.data.SessionStore

class AdminApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        AdminSessionStore.init(this)
        // AdminApiService 显式传 Authorization，但共享 ApiClient 的拦截器仍会读 SessionStore，
        // 这里初始化成空值以免抛异常。
        SessionStore.init(this)
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .diskCache(null) // 关闭图片磁盘缓存，避免图片明文落盘
            .okHttpClient(ApiClient.imageClient { AdminSessionStore.adminHeader() })
            .crossfade(true)
            .build()
}
