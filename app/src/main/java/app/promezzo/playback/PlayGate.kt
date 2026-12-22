package app.promezzo.playback

/**
 * 再生を始める・曲を切り替えるときに、ゲイン曲線ができるまで音を出さずに待つかを決める。
 *
 * - 再生を始めるとき（play）と、再生中にユーザーが曲を切り替えたとき（曲の選択、次の曲、前の曲）と
 *   シークしたときに、その位置のゲイン曲線がまだなければ、再生を止めて待つ。待つ処理（上限時間つき）は呼び出し側が行い、
 *   終わったら [onWaitEnded] を呼ぶ。
 * - 待っている間の一時停止（[onPause]）で、待つのをやめる（待ち終わっても再生しない）。
 * - 待っている間にさらに曲を切り替えたら、再生する意図を引き継いで、新しい曲で判断し直す。
 * - 自動で次の曲に進むときは、ここを通らない（ギャップレス再生を保つ。曲線がなければ、
 *   ProcessingAudioSink が Player を止めずに音の処理を保留する）。
 *
 * 「曲線がある」（curveReady）は、曲線ができている場合に加え、待つ必要がない場合（解析できない曲、処理なし、
 * 待つ時間の上限を超えた曲）でも true にする。
 * メインスレッドからだけ使う。
 */
class PlayGate {

    enum class Action {
        /** 何もしない */
        NONE,
        /** 再生を始める */
        PLAY,
        /** 再生を止めて、曲線ができるのを待つ */
        PAUSE_AND_WAIT,
        /** （すでに止まっているので）曲線ができるのを待つ */
        WAIT,
    }

    /** 曲線ができるのを待っている（待ち終わったら再生する）か */
    var waiting = false
        private set

    /** play が呼ばれた。 */
    fun onPlay(curveReady: Boolean): Action {
        waiting = !curveReady
        return if (curveReady) Action.PLAY else Action.WAIT
    }

    /**
     * コントローラー（画面、通知、ロック画面）に伝える playWhenReady。
     * 待っている間は Player を止めているが、再生する意図があるので true にする。
     * ボタンが「一時停止」の表示になり、押すと pause が呼ばれて待つのをやめる。
     */
    fun reportedPlayWhenReady(playerPlayWhenReady: Boolean): Boolean = playerPlayWhenReady || waiting

    /** 曲を切り替える直前に呼び、切り替えた後も再生する意図があるかを返す。 */
    fun wantsToPlay(playWhenReady: Boolean): Boolean = playWhenReady || waiting

    /**
     * ユーザーが曲を切り替えた、またはシークした直後。
     * @param wantsToPlay 切り替える直前の [wantsToPlay] の結果
     * @param playWhenReady 切り替えた後の Player の状態
     */
    fun afterManualSwitch(wantsToPlay: Boolean, playWhenReady: Boolean, curveReady: Boolean): Action {
        if (!wantsToPlay) {
            waiting = false
            return Action.NONE
        }
        if (curveReady) {
            waiting = false
            return if (playWhenReady) Action.NONE else Action.PLAY
        }
        waiting = true
        return if (playWhenReady) Action.PAUSE_AND_WAIT else Action.WAIT
    }

    /** 一時停止・停止された。待っていたら、待つのをやめる。 */
    fun onPause() {
        waiting = false
    }

    /** 曲線ができた、または上限時間を過ぎた。 */
    fun onWaitEnded(): Action {
        if (!waiting) return Action.NONE
        waiting = false
        return Action.PLAY
    }
}
