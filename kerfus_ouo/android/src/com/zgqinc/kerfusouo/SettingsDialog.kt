package com.zgqinc.kerfusouo

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.CheckBox
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Settings dialog that stays neutral dark for fixed presets and switches to full
 * Material You Monet colors ONLY when the dynamic palette toggle/swatch is enabled.
 */
class SettingsDialog(
    ctx: Context,
    private val view: KerfusFaceView,
    private val cb: Callbacks,
) : Dialog(ctx) {

    interface Callbacks {
        fun onPrefsChanged(themeChanged: Boolean)
        fun onSelectExpr(expr: String)
        fun onTriggerDizzy()
    }

    private val dp: Int = max(1, ctx.resources.displayMetrics.density.roundToInt())

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        rebuildContent()
    }

    private fun rebuildContent() {
        val ctx = context
        val pal = KerfusTheme.resolveDialogPalette(ctx, view.themeId)

        val cardBg = GradientDrawable().apply {
            setColor(pal.surface)
            cornerRadius = (20 * dp).toFloat()
            setStroke(dp, pal.border)
        }

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg
            setPadding(18 * dp, 16 * dp, 18 * dp, 16 * dp)
        }

        // Header
        val head = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(ctx).apply {
            text = "Kerfuś OuO 设置"
            setTextColor(pal.text)
            textSize = 17f
        }
        head.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(pillButton(ctx, "关闭", pal, accent = false).apply {
            setOnClickListener { dismiss() }
        })
        card.addView(head)

        // Quick expressions
        card.addView(sectionLabel(ctx, "快捷表情", pal))
        val hsv = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false }
        val chips = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val exprs = listOf(
            "idle" to "待机",
            "happy_1" to "开心 ><",
            "happy_2" to "歪头 Wink",
            "happy_3" to "星星眼",
            "angry_1" to "生气",
            "angry_2" to "暴怒",
            "sleep" to "睡觉",
            "dizzy" to "眩晕",
        )
        for ((key, label) in exprs) {
            val btn = pillButton(ctx, label, pal, accent = key == view.expr)
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { rightMargin = 6 * dp }
            btn.setOnClickListener {
                cb.onSelectExpr(key)
                dismiss()
            }
            chips.addView(btn, lp)
        }
        hsv.addView(chips)
        card.addView(hsv)

        // Opt-in Material You Palette toggle (controls face, dialog, system bars, AND launcher icon)
        card.addView(sectionLabel(ctx, "主题与图标", pal))
        val dynamicSupported = KerfusTheme.isDynamicSupported
        val mdyToggle = CheckBox(ctx).apply {
            text = if (dynamicSupported) {
                "启用 Material You 动态调色盘（同步图标）"
            } else {
                "Material You 动态调色盘（需 Android 12+）"
            }
            setTextColor(if (dynamicSupported) pal.text else pal.muted)
            textSize = 14f
            isEnabled = dynamicSupported
            isChecked = dynamicSupported && view.themeId == KerfusTheme.DYNAMIC_ID
            applyCheckboxTint(this, pal)
            setOnCheckedChangeListener { _, checked ->
                if (checked) {
                    if (view.themeId != KerfusTheme.DYNAMIC_ID) {
                        view.lastFixedThemeId = view.themeId
                    }
                    view.themeId = KerfusTheme.DYNAMIC_ID
                } else {
                    view.themeId = view.lastFixedThemeId.ifEmpty { KerfusTheme.CLASSIC_ID }
                }
                view.notifyThemeChanged()
                cb.onPrefsChanged(themeChanged = true)
                rebuildContent()
            }
        }
        card.addView(mdyToggle)

        val swHint = if (view.themeId == KerfusTheme.DYNAMIC_ID && dynamicSupported) {
            "当前已启用壁纸取色与主题图标"
        } else {
            "固定配色预设（不使用 MDY 取色与主题图标）"
        }
        card.addView(sectionLabel(ctx, swHint, pal))

        val swScroll = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false }
        val swRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        for (preset in KerfusTheme.FIXED_THEMES) {
            val active = preset.id == view.themeId
            val sw = View(ctx).apply {
                contentDescription = preset.label
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(preset.fg)
                    setStroke(
                        if (active) 3 * dp else 2 * dp,
                        if (active) pal.accent else KerfusTheme.withAlpha(pal.text, 0x55),
                    )
                }
                setOnClickListener {
                    view.themeId = preset.id
                    view.lastFixedThemeId = preset.id
                    view.notifyThemeChanged()
                    cb.onPrefsChanged(themeChanged = true)
                    rebuildContent()
                }
            }
            swRow.addView(
                sw,
                LinearLayout.LayoutParams(34 * dp, 34 * dp).apply { rightMargin = 10 * dp },
            )
        }
        if (dynamicSupported) {
            val mdyPreset = KerfusTheme.resolveFaceTheme(ctx, KerfusTheme.DYNAMIC_ID)
            val active = view.themeId == KerfusTheme.DYNAMIC_ID
            val mdyChip = pillButton(ctx, "壁纸", pal, accent = active).apply {
                if (!active) {
                    background = GradientDrawable().apply {
                        cornerRadius = (999 * dp).toFloat()
                        setColor(mdyPreset.bg)
                        setStroke(2 * dp, mdyPreset.fg)
                    }
                    setTextColor(mdyPreset.fg)
                }
                setOnClickListener {
                    if (view.themeId != KerfusTheme.DYNAMIC_ID) {
                        view.lastFixedThemeId = view.themeId
                    }
                    view.themeId = KerfusTheme.DYNAMIC_ID
                    view.notifyThemeChanged()
                    cb.onPrefsChanged(themeChanged = true)
                    rebuildContent()
                }
            }
            swRow.addView(mdyChip)
        }
        swScroll.addView(swRow)
        card.addView(swScroll)

        // Behavior toggles (0u0 options)
        card.addView(sectionLabel(ctx, "交互开关（0u0 逻辑）", pal))
        addToggle(ctx, card, "锁定当前表情", view.lockEmotions, pal) {
            view.lockEmotions = it; cb.onPrefsChanged(false)
        }
        addToggle(ctx, card, "固定心情（停止自动变化）", view.staticMood, pal) {
            view.staticMood = it; cb.onPrefsChanged(false)
        }
        addToggle(ctx, card, "禁用嘴部拉伸", view.disableMouthStretch, pal) {
            view.disableMouthStretch = it; cb.onPrefsChanged(false)
        }
        addToggle(ctx, card, "禁用倾斜眨眼（重力）", view.disableTiltWink, pal) {
            view.disableTiltWink = it; cb.onPrefsChanged(false)
        }
        addToggle(ctx, card, "允许挂机睡觉（关闭常亮）", view.allowSleep, pal) {
            view.allowSleep = it
            view.applyKeepScreenOn()
            cb.onPrefsChanged(false)
        }
        addToggle(ctx, card, "隐藏右上角按钮（双击空白打开）", view.hideCornerBtn, pal) {
            view.hideCornerBtn = it; cb.onPrefsChanged(false)
        }
        addToggle(ctx, card, "显示操作提示（Toast）", view.showToast, pal) {
            view.showToast = it; cb.onPrefsChanged(false)
        }

        // Mood SeekBar
        val moodLabel = sectionLabel(ctx, "心情值：${view.mood} / 20", pal)
        card.addView(moodLabel)
        val seek = SeekBar(ctx).apply {
            max = 20
            progress = view.mood
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                progressTintList = ColorStateList.valueOf(pal.accent)
                thumbTintList = ColorStateList.valueOf(pal.accent)
            }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        view.updateMood(progress)
                        moodLabel.text = "心情值：$progress / 20"
                        cb.onPrefsChanged(false)
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {}
            })
        }
        card.addView(seek)

        // Footer
        val foot = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val fLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = 12 * dp }
        val credit = TextView(ctx).apply {
            text = "github.com/ZGQ-inc/kerfus-pet · MIT / CC BY-NC-SA 4.0"
            setTextColor(pal.link)
            textSize = 11f
            setOnClickListener {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/ZGQ-inc/kerfus-pet")))
            }
        }
        foot.addView(credit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        foot.addView(pillButton(ctx, "摇晃眩晕", pal, accent = true).apply {
            setOnClickListener {
                cb.onTriggerDizzy()
                dismiss()
            }
        })
        card.addView(foot, fLp)

        val scroll = ScrollView(ctx).apply { addView(card) }
        setContentView(scroll)

        window?.let { w ->
            val maxW = minOf((460 * dp), (ctx.resources.displayMetrics.widthPixels * 0.88f).toInt())
            w.setLayout(maxW, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    private fun sectionLabel(ctx: Context, text: String, pal: KerfusTheme.DialogPalette): TextView =
        TextView(ctx).apply {
            this.text = text
            setTextColor(pal.muted)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = 10 * dp
                bottomMargin = 4 * dp
            }
        }

    private fun addToggle(
        ctx: Context,
        parent: LinearLayout,
        label: String,
        init: Boolean,
        pal: KerfusTheme.DialogPalette,
        onToggle: (Boolean) -> Unit,
    ) {
        val cbView = CheckBox(ctx).apply {
            text = label
            setTextColor(pal.text)
            textSize = 14f
            isChecked = init
            applyCheckboxTint(this, pal)
            setOnCheckedChangeListener { _, checked -> onToggle(checked) }
        }
        parent.addView(cbView)
    }

    private fun applyCheckboxTint(cb: CheckBox, pal: KerfusTheme.DialogPalette) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            cb.buttonTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(pal.accent, pal.muted),
            )
        }
    }

    private fun pillButton(
        ctx: Context,
        label: String,
        pal: KerfusTheme.DialogPalette,
        accent: Boolean,
    ): Button = Button(ctx).apply {
        isAllCaps = false
        text = label
        setTextColor(if (accent) pal.onAccent else pal.text)
        textSize = 13f
        minimumHeight = 34 * dp
        minHeight = 34 * dp
        setPadding(14 * dp, 6 * dp, 14 * dp, 6 * dp)
        background = GradientDrawable().apply {
            cornerRadius = (999 * dp).toFloat()
            setColor(if (accent) pal.accent else pal.chipBg)
            setStroke(dp, if (accent) pal.accent else pal.chipBorder)
        }
    }
}
