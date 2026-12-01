package com.lypix66.smartremoteai.protocol

/** Android TV Remote v2 command channel (port 6466), RemoteMessage fields. */
object RemoteProtocol {
    const val PORT = 6466

    const val FIELD_CONFIGURE = 1
    const val FIELD_SET_ACTIVE = 2
    const val FIELD_ERROR = 3
    const val FIELD_PING_REQUEST = 8
    const val FIELD_PING_RESPONSE = 9
    const val FIELD_KEY_INJECT = 10
    const val FIELD_IME_KEY_INJECT = 20
    const val FIELD_IME_BATCH_EDIT = 21
    const val FIELD_IME_SHOW_REQUEST = 22
    const val FIELD_START = 40
    const val FIELD_SET_VOLUME_LEVEL = 50
    const val FIELD_APP_LINK = 90

    // Feature bits negotiated in remote_configure.
    const val FEATURE_PING = 1
    const val FEATURE_KEY = 2
    const val FEATURE_IME = 4
    const val FEATURE_POWER = 32
    const val FEATURE_VOLUME = 64
    const val FEATURE_APP_LINK = 512
    const val WANTED_FEATURES = 622 // value used by the official app and androidtvremote2

    const val DIRECTION_DOWN = 1
    const val DIRECTION_UP = 2
    const val DIRECTION_SHORT = 3

    fun configureResponse(features: Int, model: String, vendor: String, packageName: String, appVersion: String): ByteArray =
        ProtoWriter().message(FIELD_CONFIGURE) {
            int(1, features)
            message(2) {
                string(1, model); string(2, vendor); int(3, 1); string(4, "1")
                string(5, packageName); string(6, appVersion)
            }
        }.toByteArray()

    fun setActiveResponse(features: Int): ByteArray =
        ProtoWriter().message(FIELD_SET_ACTIVE) { int(1, features) }.toByteArray()

    fun pingResponse(value: Long): ByteArray =
        ProtoWriter().message(FIELD_PING_RESPONSE) { int(1, value) }.toByteArray()

    fun key(keyCode: Int, direction: Int): ByteArray =
        ProtoWriter().message(FIELD_KEY_INJECT) { int(1, keyCode); int(2, direction) }.toByteArray()

    fun appLink(link: String): ByteArray =
        ProtoWriter().message(FIELD_APP_LINK) { string(1, link) }.toByteArray()

    /** Same message shape as androidtvremote2 send_text. */
    fun imeText(imeCounter: Int, fieldCounter: Int, text: String): ByteArray {
        val cursor = text.length - 1
        return ProtoWriter().message(FIELD_IME_BATCH_EDIT) {
            int(1, imeCounter)
            int(2, fieldCounter)
            message(3) {
                int(1, 1)
                message(2) { int(1, cursor); int(2, cursor); string(3, text) }
            }
        }.toByteArray()
    }
}

/** Android KeyEvent codes sent through remote_key_inject. */
object KeyCode {
    const val HOME = 3
    const val BACK = 4
    const val DPAD_UP = 19
    const val DPAD_DOWN = 20
    const val DPAD_LEFT = 21
    const val DPAD_RIGHT = 22
    const val DPAD_CENTER = 23
    const val VOLUME_UP = 24
    const val VOLUME_DOWN = 25
    const val POWER = 26
    const val ENTER = 66
    const val DEL = 67
    const val MENU = 82
    const val SEARCH = 84
    const val MEDIA_PLAY_PAUSE = 85
    const val MEDIA_REWIND = 89
    const val MEDIA_FAST_FORWARD = 90
    const val VOLUME_MUTE = 164
    const val SETTINGS = 176
    const val TV_INPUT = 178
}
