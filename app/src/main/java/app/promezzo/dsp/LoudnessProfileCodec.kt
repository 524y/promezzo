package app.promezzo.dsp

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * 解析結果（ブロックごとのエネルギー）をファイルに保存する形式。
 *
 * [key] にはファイルの更新日時とサイズを入れ、ファイルが変わったら解析し直す。
 */
object LoudnessProfileCodec {

    private const val MAGIC = 0x504D5A4C // "PMZL"
    // 2：解析のデコード形式を修正したので、バージョン 1 の結果は解析し直す
    private const val VERSION = 2

    fun write(out: OutputStream, key: String, energies: FloatArray) {
        val data = DataOutputStream(out.buffered())
        data.writeInt(MAGIC)
        data.writeInt(VERSION)
        data.writeUTF(key)
        data.writeInt(energies.size)
        for (e in energies) data.writeFloat(e)
        data.flush()
    }

    /** 保存した結果が [key] のものか（ヘッダーだけを読む）。 */
    fun matches(input: InputStream, key: String): Boolean = try {
        val data = DataInputStream(input.buffered(256))
        data.readInt() == MAGIC && data.readInt() == VERSION && data.readUTF() == key
    } catch (e: IOException) {
        false
    }

    /** 保存した結果を読む。形式が違う、または [key] が一致しないときは null。 */
    fun read(input: InputStream, key: String): FloatArray? = try {
        val data = DataInputStream(input.buffered())
        if (data.readInt() != MAGIC || data.readInt() != VERSION || data.readUTF() != key) {
            null
        } else {
            val n = data.readInt()
            if (n < 0 || n > 100_000_000) null else FloatArray(n) { data.readFloat() }
        }
    } catch (e: IOException) {
        null
    }
}
