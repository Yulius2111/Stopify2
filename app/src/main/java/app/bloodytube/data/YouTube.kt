package app.bloodytube.data

import app.bloodytube.engine.*
import org.json.JSONArray
import org.json.JSONObject

/** Permintaan sisi musik ke engine, sama dengan BloodyTube. */
object YouTube {
    private fun mine(vararg more: Pair<String, Any>): Map<String, Any> = mapOf<String, Any>("cookie" to Account.cookie) + more
    private suspend fun obj(op: String, vararg more: Pair<String, Any>) = Engine.ask(op, mine(*more)) as JSONObject
    private suspend fun list(op: String, vararg more: Pair<String, Any>) = Engine.ask(op, mine(*more)) as JSONArray

    suspend fun home(mood: String = ""): MusicHome = obj("home", "text" to mood).musicHome()
    suspend fun moreHome(next: String): MusicHome = obj("home_more", "next" to next).musicHome()
    suspend fun songs(query: String): List<Track> = list("songs", "text" to query).read { it.track() }
    /** [kind] is artists, albums or playlists. */
    suspend fun cards(query: String, kind: String): List<Card> = list("cards", "text" to query, "params" to kind).read { it.card() }
    suspend fun mix(id: String): Songs = obj("mix", "id" to id).songs()
    suspend fun moreMix(next: String): Songs = obj("mix_more", "next" to next).songs()
    /** Songs like this one. */
    suspend fun radio(id: String): List<Track> = obj("mix", "id" to "RDAMVM$id").songs().tracks
}
