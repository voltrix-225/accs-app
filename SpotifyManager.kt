package com.example.accs_android

import android.content.Context
import android.util.Log
import android.widget.Toast
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote

object SpotifyManager {

    private const val CLIENT_ID = "ca023b70db2e4c49ac678ff708fea2b4"
    private const val REDIRECT_URI = "accs-android://callback"

    var spotifyAppRemote: SpotifyAppRemote? = null
    var isConnected = false

    fun connect(context: Context, onConnectedAction: (() -> Unit)? = null) {

        if (spotifyAppRemote?.isConnected == true) {
            onConnectedAction?.invoke()
            return
        }

        val params = ConnectionParams.Builder(CLIENT_ID)
            .setRedirectUri(REDIRECT_URI)
            .showAuthView(true)
            .build()

        SpotifyAppRemote.connect(context, params,
            object : Connector.ConnectionListener {

                override fun onConnected(appRemote: SpotifyAppRemote) {
                    spotifyAppRemote = appRemote
                    Log.d("SPOTIFY", "Connected")

                    // 🔥 THIS IS KEY
                    onConnectedAction?.invoke()
                }

                override fun onFailure(error: Throwable) {
                    Log.e("SPOTIFY", "Error: ${error.message}")
                }
            })
    }

    fun playFromSearch(query: String) {
        spotifyAppRemote?.playerApi?.play("spotify:search:$query")
    }
    fun playTrackByName(context: Context, name: String) {

        val trackUri = when (name.lowercase()) {
            "believer" -> "spotify:track:0pqnGHJpmpxLKifKRmU6WP"
            "shape of you" -> "spotify:track:7qiZfU4dY1lWllzX7mPBI3"
            else -> null
        }

        if (trackUri == null) {
            Log.d("SPOTIFY", "Song not mapped: $name")
            return
        }

        if (spotifyAppRemote?.isConnected == true) {
            spotifyAppRemote?.playerApi?.play(trackUri)
        } else {
            connect(context) {
                spotifyAppRemote?.playerApi?.play(trackUri)
            }
        }
    }


    fun pause(context: Context) {
        if (!isConnected || spotifyAppRemote == null) {
            Toast.makeText(context, "Spotify not connected", Toast.LENGTH_SHORT).show()
            return
        }

        spotifyAppRemote!!.playerApi.pause()
    }

    fun resume(context: Context) {
        if (!isConnected || spotifyAppRemote == null) {
            Toast.makeText(context, "Spotify not connected", Toast.LENGTH_SHORT).show()
            return
        }

        spotifyAppRemote!!.playerApi.resume()
    }

    fun next(context: Context) {
        if (!isConnected || spotifyAppRemote == null) {
            Toast.makeText(context, "Spotify not connected", Toast.LENGTH_SHORT).show()
            return
        }

        spotifyAppRemote!!.playerApi.skipNext()
    }

    fun previous(context: Context) {
        if (!isConnected || spotifyAppRemote == null) {
            Toast.makeText(context, "Spotify not connected", Toast.LENGTH_SHORT).show()
            return
        }

        spotifyAppRemote!!.playerApi.skipPrevious()
    }
    fun ensureConnected(context: Context, onReady: () -> Unit) {

        if (spotifyAppRemote?.isConnected == true) {
            onReady()
            return
        }

        val params = ConnectionParams.Builder(CLIENT_ID)
            .setRedirectUri(REDIRECT_URI)
            .showAuthView(true)
            .build()

        SpotifyAppRemote.connect(context, params,
            object : Connector.ConnectionListener {

                override fun onConnected(appRemote: SpotifyAppRemote) {
                    spotifyAppRemote = appRemote
                    Log.d("SPOTIFY", "Connected")

                    // 🔥 WAIT FOR PLAYER STATE (CRITICAL)
                    appRemote.playerApi.subscribeToPlayerState().setEventCallback {
                        Log.d("SPOTIFY", "Player ready")
                        onReady()
                    }
                }

                override fun onFailure(error: Throwable) {
                    Log.e("SPOTIFY", "Error: ${error.message}")
                    Toast.makeText(context, "Spotify connection failed", Toast.LENGTH_SHORT).show()
                }
            })
    }
}