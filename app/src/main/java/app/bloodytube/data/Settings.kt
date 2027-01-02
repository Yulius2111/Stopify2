package app.bloodytube.data

class Flag(val value: Boolean)

/** Pengaturan tampilan yang dibaca file BloodyTube; di sini tetesan darah selalu nyala. */
object Settings { val bloodEffects = Flag(true) }
