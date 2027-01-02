package app.bloodytube.ui.music

import app.bloodytube.engine.Track
import app.bloodytube.ui.Nav

internal fun playOne(track: Track) = Nav.pick(track)
internal fun playAll(tracks: List<Track>, from: Int = 0) { if (tracks.isNotEmpty()) Nav.play(tracks, from) }
