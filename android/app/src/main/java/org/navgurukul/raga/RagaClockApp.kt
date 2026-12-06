package org.navgurukul.raga

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import okhttp3.OkHttpClient

class RagaClockApp : Application(), ImageLoaderFactory {

    /**
     * Artist portraits come from Wikimedia, which enforces a User-Agent policy:
     * it answers 403 to clients that do not identify themselves, and OkHttp's
     * default agent is refused. Every portrait silently fell back to an initials
     * tile because of this — it looked like a flaky network, but the server was
     * turning us away.
     *
     * The agent below follows Wikimedia's policy: a product name, a version and
     * a contact URL.
     *
     * https://meta.wikimedia.org/wiki/User-Agent_policy
     */
    override fun newImageLoader(): ImageLoader {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("User-Agent", USER_AGENT)
                        .build()
                )
            }
            .build()

        return ImageLoader.Builder(this)
            .okHttpClient(client)
            .crossfade(true)
            .build()
    }

    private companion object {
        const val USER_AGENT =
            "RagaClock/${BuildConfig.VERSION_NAME} " +
                "(https://github.com/abhishekgupta92/raga-clock; Navgurukul)"
    }
}
