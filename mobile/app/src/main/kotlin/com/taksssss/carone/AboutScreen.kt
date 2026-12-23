package com.taksssss.carone

import android.content.Context
import android.graphics.Color
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView

/**
 * 关于页（底栏第三个目的地）：版本信息 + 项目说明 + 参考项目 + 打赏。
 * 版式同首页/设置页；构建时刻不上屏（版本号已能自证包）。
 */
internal class AboutScreen(c: Context, private val a: Actions) : ScrollView(c) {

    interface Actions {
        /** 用系统浏览器打开项目或参考仓库。 */
        fun onOpenUrl(url: String)
    }

    init {
        background = Ui.pageBg(c)
        isFillViewport = true
        overScrollMode = OVER_SCROLL_ALWAYS
        isVerticalScrollBarEnabled = false
        clipToPadding = false
        Ui.padForSystemBars(this)

        val body = LinearLayout(c)
        body.orientation = LinearLayout.VERTICAL
        val padH = Ui.dp(c, 16f)
        // 底部留出底栏高度（56+6，统一到 88dp），否则胶囊上方会空出色带
        body.setPadding(padH, Ui.dp(c, 16f), padH, Ui.dp(c, 88f))
        addView(body, ViewGroup.LayoutParams(Ui.MATCH, Ui.WRAP))

        body.addView(Ui.pageHeader(c, "关于", null))

        Ui.section(body, c, "版 本")
        val ver = Ui.card(c)
        ver.addView(Ui.row(c, "版本", null, Ver.VERSION, false, click = null).view)
        Ui.divider(ver, c)
        ver.addView(
            Ui.row(c, "设备", null, Build.MANUFACTURER + " " + Build.MODEL, false, click = null).view
        )
        Ui.divider(ver, c)
        ver.addView(
            Ui.row(
                c, "系统", null,
                "Android " + Build.VERSION.RELEASE + "（API " + Build.VERSION.SDK_INT + "）",
                false, click = null
            ).view
        )
        val vlp = LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP)
        vlp.topMargin = Ui.dp(c, 2f)
        body.addView(ver, vlp)

        Ui.section(body, c, "项 目 说 明")
        val intro = Ui.card(c)
        val introText = Ui.label(c, PROJECT_NOTE, 15f, Ui.TEXT, false)
        introText.setLineSpacing(Ui.dp(c, 4f).toFloat(), 1f)
        val side = Ui.dp(c, Ui.PAGE_MARGIN.toFloat())
        introText.setPadding(side, Ui.dp(c, 18f), side, Ui.dp(c, 18f))
        intro.addView(introText, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
        val ilp = LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP)
        ilp.topMargin = Ui.dp(c, 2f)
        body.addView(intro, ilp)

        Ui.section(body, c, "开 源")
        val repos = Ui.card(c)
        repos.addView(
            Ui.row(
                c, "本项目", "irwinwu/Careasy", null, true,
                icon = M3Icon(c, M3Icon.GITHUB, false, Ui.PRIMARY),
                click = View.OnClickListener { a.onOpenUrl(CAREASY_URL) }
            ).view
        )
        Ui.divider(repos, c)
        repos.addView(
            Ui.row(
                c, "手机端参考的项目", "taksssss/carone（CarOne）", null, true,
                icon = M3Icon(c, M3Icon.GITHUB, false, Ui.PRIMARY),
                click = View.OnClickListener { a.onOpenUrl(CARONE_URL) }
            ).view
        )
        Ui.divider(repos, c)
        repos.addView(
            Ui.row(
                c, "车机端参考的项目", "EVOL-Z/ZCarlink", null, true,
                icon = M3Icon(c, M3Icon.GITHUB, false, Ui.PRIMARY),
                click = View.OnClickListener { a.onOpenUrl(ZCARLINK_URL) }
            ).view
        )
        val reposLp = LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP)
        reposLp.topMargin = Ui.dp(c, 2f)
        body.addView(repos, reposLp)

        Ui.section(body, c, "打 赏")
        val support = Ui.card(c)
        support.gravity = Gravity.CENTER_HORIZONTAL
        val supportText = Ui.label(c, SUPPORT_NOTE, 15f, Ui.TEXT, false)
        supportText.gravity = Gravity.CENTER
        supportText.setLineSpacing(Ui.dp(c, 4f).toFloat(), 1f)
        supportText.setPadding(side, Ui.dp(c, 20f), side, 0)
        support.addView(supportText, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP))

        val qrRes = resources.getIdentifier("wechat_pay_qr", "drawable", c.packageName)
        if (qrRes != 0) {
            val qr = ImageView(c)
            qr.setImageResource(qrRes)
            qr.contentDescription = "微信收款二维码"
            qr.scaleType = ImageView.ScaleType.FIT_CENTER
            val qrPad = Ui.dp(c, 7f)
            qr.setPadding(qrPad, qrPad, qrPad, qrPad)
            qr.background = Ui.bg(Color.WHITE, 20f, c)
            qr.clipToOutline = true
            val qlp = LinearLayout.LayoutParams(Ui.dp(c, 220f), Ui.dp(c, 220f))
            qlp.gravity = Gravity.CENTER_HORIZONTAL
            qlp.topMargin = Ui.dp(c, 16f)
            qlp.bottomMargin = Ui.dp(c, 22f)
            support.addView(qr, qlp)
        }
        val supportLp = LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP)
        supportLp.topMargin = Ui.dp(c, 2f)
        body.addView(support, supportLp)
    }

    companion object {
        const val CAREASY_URL = "https://github.com/irwinwu/Careasy"
        const val CARONE_URL = "https://github.com/taksssss/carone"
        const val ZCARLINK_URL = "https://github.com/EVOL-Z/ZCarlink"

        const val PROJECT_NOTE =
            "Careasy这项目是基于zcarlink车机端和carone手机端的代码以及carmode、xianycar+的思路做成的"

        const val SUPPORT_NOTE =
            "如果能帮助到你的车机实现车载投屏互联，可以请我喝一杯咖啡吗？"
    }
}
