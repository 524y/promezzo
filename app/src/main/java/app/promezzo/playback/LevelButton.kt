package app.promezzo.playback

import android.content.Context
import android.os.Bundle
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.SessionCommand
import app.promezzo.R
import app.promezzo.dsp.Preset
import app.promezzo.dsp.ProcessingLevel

/**
 * 通知とロック画面の再生パネルに出す、処理の強さのボタン。
 *
 * 今の強さをアイコン（OFF・L・H。小さく表示されるので、Low と High は頭文字にする）で示し、押すと次の段階に切り替える（[ProcessingLevel.next]）。パネルでアプリが使える枠は
 * 2 つしかなく、3 段階を並べられないので、1 つのボタンにする。
 */
@OptIn(UnstableApi::class)
object LevelButton {
    val COMMAND = SessionCommand("app.promezzo.NEXT_LEVEL", Bundle.EMPTY)

    /** 今の強さが [level] のときのボタン。 */
    fun of(context: Context, level: Int): CommandButton =
        CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setCustomIconResId(iconOf(level))
            // パネルには表示されず、読み上げ（TalkBack）に使われる
            .setDisplayName(context.getString(R.string.level_button, ProcessingLevel.label(level)))
            .setSessionCommand(COMMAND)
            // 前の曲・次の曲のボタンは置き換えず、残りの枠に出す
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

    @DrawableRes
    private fun iconOf(level: Int): Int = when (ProcessingLevel.presetOf(level)) {
        null -> R.drawable.ic_level_off
        Preset.LOW -> R.drawable.ic_level_low
        Preset.HIGH -> R.drawable.ic_level_high
    }
}
