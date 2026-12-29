package com.zgqinc.kerfusouo.data

import android.content.Context
import android.graphics.Color
import android.graphics.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

/**
 * Loads and compiles exact cubic-Bezier keyframe clips and 01_idle.svg wander clips
 * from assets/kerfus_poses.json on Dispatchers.IO.
 */
class KerfusPoseRepository(private val appContext: Context) {

    suspend fun loadPoses(): KerfusPoseBundle = withContext(Dispatchers.IO) {
        val jsonText = appContext.assets.open("kerfus_poses.json").use { input ->
            BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8)).use { it.readText() }
        }
        val root = JSONObject(jsonText)

        val spiralArr = root.getJSONArray("dizzySpiral")
        val spiral = Path()
        for (i in 0 until spiralArr.length()) {
            val pt = spiralArr.getJSONArray(i)
            val x = pt.getDouble(0).toFloat()
            val y = pt.getDouble(1).toFloat()
            if (i == 0) spiral.moveTo(x, y) else spiral.lineTo(x, y)
        }

        val clips = HashMap<String, ClipData>()
        val clipsObj = root.getJSONObject("clips")
        val names = clipsObj.names()
        if (names != null) {
            for (ni in 0 until names.length()) {
                val key = names.getString(ni)
                val c = clipsObj.getJSONObject(key)
                val fps = c.getInt("fps")
                val frArr = c.getJSONArray("frames")
                val frames = ArrayList<List<ShapeLayer>>(frArr.length())
                for (fi in 0 until frArr.length()) {
                    val lyArr = frArr.getJSONArray(fi)
                    val layers = ArrayList<ShapeLayer>(lyArr.length())
                    for (li in 0 until lyArr.length()) {
                        val ly = lyArr.getJSONObject(li)
                        val tp = ly.getString("t")
                        val hex = ly.getString("f")
                        val col = Color.parseColor(hex)
                        val op = ly.getDouble("o").toFloat()
                        if (tp == "p") {
                            layers.add(
                                ShapeLayer(
                                    isCircle = false,
                                    path = parseSvgPath(ly.getString("d")),
                                    cx = 0f,
                                    cy = 0f,
                                    r = 0f,
                                    fillColor = col,
                                    isPrimaryWhite = hex.equals("#fdfdfd", ignoreCase = true),
                                    alpha = op,
                                )
                            )
                        } else {
                            layers.add(
                                ShapeLayer(
                                    isCircle = true,
                                    path = null,
                                    cx = ly.getDouble("x").toFloat(),
                                    cy = ly.getDouble("y").toFloat(),
                                    r = ly.getDouble("r").toFloat(),
                                    fillColor = col,
                                    isPrimaryWhite = false,
                                    alpha = op,
                                )
                            )
                        }
                    }
                    frames.add(layers)
                }
                val seqArr = c.getJSONArray("seq")
                val tlList = ArrayList<Int>()
                for (si in 0 until seqArr.length()) {
                    val pair = seqArr.getJSONArray(si)
                    val fIdx = pair.getInt(0)
                    val hold = pair.getInt(1)
                    repeat(hold) { tlList.add(fIdx) }
                }
                clips[key] = ClipData(fps, frames, tlList.toIntArray())
            }
        }

        val idleClips = ArrayList<IdleClipData>()
        val icArr = root.optJSONArray("idleClips")
        if (icArr != null) {
            for (ci in 0 until icArr.length()) {
                val ic = icArr.getJSONObject(ci)
                val fps = ic.getInt("fps")
                val frs = ic.getJSONArray("frames")
                val list = ArrayList<IdleFrame>(frs.length())
                for (fi in 0 until frs.length()) {
                    val fr = frs.getJSONObject(fi)
                    val bs = fr.getJSONArray("b")
                    val brows = Array(2) { bi ->
                        val ba = bs.getJSONArray(bi)
                        FloatArray(6) { j -> ba.getDouble(j).toFloat() }
                    }
                    val rs = fr.getJSONArray("r")
                    val rects = Array(4) { ri ->
                        val ra = rs.getJSONArray(ri)
                        FloatArray(5) { j -> ra.getDouble(j).toFloat() }
                    }
                    list.add(IdleFrame(brows, rects))
                }
                idleClips.add(IdleClipData(fps, list))
            }
        }

        KerfusPoseBundle(clips = clips, idleClips = idleClips, dizzySpiralPath = spiral)
    }

    companion object {
        /** Parse M/L/C/Z SVG paths emitted by subpixel_bezier.py into EVEN_ODD Android Paths. */
        fun parseSvgPath(d: String): Path {
            val p = Path().apply { fillType = Path.FillType.EVEN_ODD }
            val len = d.length
            var i = 0
            var cmd = '\u0000'
            val nums = FloatArray(6)
            while (i < len) {
                while (i < len && (d[i] <= ' ' || d[i] == ',')) i++
                if (i >= len) break
                val ch = d[i]
                if (ch in 'A'..'Z' || ch in 'a'..'z') {
                    cmd = ch
                    i++
                }
                if (cmd == 'Z' || cmd == 'z') {
                    p.close()
                    cmd = '\u0000'
                    continue
                }
                val need = if (cmd == 'C') 6 else 2
                var got = 0
                while (got < need && i < len) {
                    while (i < len && (d[i] <= ' ' || d[i] == ',')) i++
                    if (i >= len) break
                    val nc = d[i]
                    if (nc in 'A'..'Z' || nc in 'a'..'z') break
                    val start = i
                    if (nc == '-' || nc == '+') i++
                    while (i < len && (d[i] in '0'..'9' || d[i] == '.')) i++
                    nums[got++] = d.substring(start, i).toFloat()
                }
                when {
                    cmd == 'M' && got == 2 -> {
                        p.moveTo(nums[0], nums[1])
                        cmd = 'L'
                    }
                    cmd == 'L' && got == 2 -> p.lineTo(nums[0], nums[1])
                    cmd == 'C' && got == 6 -> p.cubicTo(nums[0], nums[1], nums[2], nums[3], nums[4], nums[5])
                }
            }
            return p
        }
    }
}
