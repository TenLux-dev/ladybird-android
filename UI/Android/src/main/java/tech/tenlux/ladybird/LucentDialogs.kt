/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

package tech.tenlux.ladybird

import android.app.Activity
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.Settings
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Диалоги в стиле Lucent: тёмная «шторка» снизу с рядами (иконка, заголовок, подпись, галочка).
 * Один и тот же вид у меню браузера, вкладок, истории и настроек.
 */
object LucentDialogs {
    // Цвета берём из палитры ThemeHelper: светлая/тёмная/AMOLED и выбранный пользователем акцент.
    private fun color(activity: android.app.Activity, resource: Int): Int = resource
    private val Activity.palette: tech.tenlux.ladybird.ThemeHelper.Palette
        get() = tech.tenlux.ladybird.ThemeHelper.palette(this)

    data class Item(
        val title: String,
        val subtitle: String? = null,
        val iconRes: Int? = null,
        val bitmap: Bitmap? = null,
        val checked: Boolean = false,
        val accent: Boolean = false,
        val enabled: Boolean = true,
        val swatch: Int? = null,
        val checkState: CheckState? = null,
    )

    /** Живой статус строки в шторке «фоновая работа»: CHECKED — включено/ок, UNCHECKED — выключено/плохо, UNKNOWN — неизвестно. */
    enum class CheckState { CHECKED, UNCHECKED, UNKNOWN }

    // Последняя показанная шторка: нужна, чтобы закрыть её при onDestroy, а не ловить WindowLeaked.
    private var currentDialog: Dialog? = null

    fun dismissCurrent() {
        // Ссылку сбрасываем до dismiss(): OnDismissListener может прийти синхронно и увидеть уже другую шторку.
        val dialog = currentDialog
        currentDialog = null
        if (dialog == null || !dialog.isShowing)
            return
        try {
            dialog.dismiss()
        } catch (_: IllegalArgumentException) {
            // Окно уже отцеплено от WindowManager (activity пересоздана системой/сменой темы, шторку закрыл
            // жизненный цикл) — закрывать нечего. Раньше здесь падал UI-поток на Transsion/Android 14.
        } catch (_: IllegalStateException) {
            // Диалог уже ушёл из окна — ссылку уже сбросили, повторно не роняем приложение.
        }
    }

    /** 0.3.1: открыт ли сейчас какой-либо диалог/шторка (выгрузка вкладок не трогает такие моменты). */
    fun isShowing(): Boolean = currentDialog?.isShowing == true

    /** Иконка живого статуса фоновой работы вместо текстовых ✓/☐/— (чтобы не было tofu-заглушек). */
    private fun statusIcon(activity: Activity, state: CheckState): ImageView =
        ImageView(activity).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            when (state) {
                CheckState.CHECKED -> {
                    setImageResource(R.drawable.ic_check_circle)
                    setColorFilter(activity.palette.accent)
                }
                CheckState.UNCHECKED -> {
                    setImageResource(R.drawable.ic_cancel)
                    setColorFilter(activity.palette.dim)
                }
                CheckState.UNKNOWN -> {
                    setImageResource(R.drawable.ic_help)
                    setColorFilter(activity.palette.dim)
                }
            }
        }

    /** Дескриптор окна прогресса: обновляется из фонового потока, закрывается когда угодно. */
    class ProgressHandle internal constructor(
        private val dialog: Dialog,
        private val message: TextView,
        private val bar: android.widget.ProgressBar,
        private val activity: Activity,
    ) {
        /** percent < 0 — неопределённый прогресс (например, проверка SHA-256). */
        fun update(percent: Int, text: String?) {
            activity.runOnUiThread {
                if (text != null)
                    message.text = text
                if (percent < 0) {
                    bar.isIndeterminate = true
                } else {
                    bar.isIndeterminate = false
                    bar.progress = percent.coerceIn(0, 100)
                }
            }
        }

        fun dismiss() {
            activity.runOnUiThread {
                if (dialog.isShowing)
                    dialog.dismiss()
                if (currentDialog === dialog)
                    currentDialog = null
            }
        }
    }

    /**
     * Окно с индикатором: используется при скачивании обновления, когда приложение несколько
     * секунд не может реагировать на нажатия, а пользователь должен видеть, что идёт работа.
     */
    fun progress(activity: Activity, title: String, messageText: String, cancelable: Boolean = false): ProgressHandle? {
        if (activity.isFinishing || activity.isDestroyed)
            return null
        dismissCurrent()
        val dialog = Dialog(activity, ThemeHelper.sheetThemeRes(activity))
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(activity, 20).toFloat()
                setColor(activity.palette.sheet)
                setStroke(dp(activity, 1), activity.palette.line)
            }
            setPadding(dp(activity, 18), dp(activity, 16), dp(activity, 18), dp(activity, 18))
        }

        root.addView(TextView(activity).apply {
            text = title
            setTextColor(activity.palette.dim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            letterSpacing = 0.06f
            isAllCaps = true
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        })

        val message = TextView(activity).apply {
            text = messageText
            setTextColor(activity.palette.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(0, dp(activity, 10), 0, dp(activity, 4))
        }
        root.addView(message)

        val bar = android.widget.ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
        }
        root.addView(bar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(activity, 6),
        ).apply { topMargin = dp(activity, 10) })

        dialog.setContentView(root)
        dialog.setCancelable(cancelable)
        dialog.window?.let { window ->
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            window.setGravity(Gravity.BOTTOM)
            window.setDimAmount(0.6f)
            window.decorView.setPadding(dp(activity, 10), 0, dp(activity, 10), dp(activity, 10))
        }
        dialog.setOnDismissListener {
            if (currentDialog === dialog)
                currentDialog = null
        }
        currentDialog = dialog
        dialog.show()
        return ProgressHandle(dialog, message, bar, activity)
    }

    /**
     * B9a: одна строка шторки (иконка/фавиконка → название + подпись → индикатор). Вынесено из [sheet],
     * чтобы ту же строку использовала поисковая шторка [searchSheet].
     */
    private fun buildRow(
        activity: Activity,
        item: Item,
        onClick: () -> Unit,
        onLongClick: (() -> Boolean)? = null,
    ): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 12), dp(activity, 12))
            background = activity.getDrawable(R.drawable.sheet_row_bg)
            isClickable = true
            alpha = if (item.enabled) 1f else 0.4f
        }

        // Слева: свотч цвета, фавиконка, векторная иконка или статус фоновой работы.
        // Букв-заглушек больше нет — если иконки нет, строка просто идёт без неё.
        val leading: View? = item.swatch?.let { color ->
            View(activity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                    setStroke(dp(activity, 1), activity.palette.line)
                }
            }
        } ?: item.bitmap?.let { bitmap ->
            ImageView(activity).apply {
                setImageBitmap(bitmap)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
        } ?: item.iconRes?.let { icon ->
            ImageView(activity).apply {
                setImageResource(icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setColorFilter(if (item.accent) activity.palette.accent else activity.palette.text)
            }
        } ?: item.checkState?.let { state -> statusIcon(activity, state) }
        if (leading != null) {
            leading.layoutParams = LinearLayout.LayoutParams(dp(activity, 24), dp(activity, 24))
            row.addView(leading)
        }

        val texts = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = if (leading != null) dp(activity, 12) else 0
            }
        }
        texts.addView(TextView(activity).apply {
            text = item.title
            setTextColor(if (item.accent) activity.palette.accent else activity.palette.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        })
        item.subtitle?.let { subtitle ->
            texts.addView(TextView(activity).apply {
                text = subtitle
                setTextColor(activity.palette.dim)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
        }
        row.addView(texts)

        // Статус фоновой работы: иконка справа, когда слева уже стоит тематическая иконка.
        if (item.iconRes != null && item.checkState != null) {
            val status = statusIcon(activity, item.checkState)
            status.layoutParams = LinearLayout.LayoutParams(dp(activity, 20), dp(activity, 20)).apply {
                marginStart = dp(activity, 8)
            }
            row.addView(status)
        }

        // Выбранный пункт отмечаем галочкой, а не точкой-заглушкой.
        if (item.checked) {
            val check = ImageView(activity).apply {
                setImageResource(R.drawable.ic_check)
                setColorFilter(activity.palette.accent)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            check.layoutParams = LinearLayout.LayoutParams(dp(activity, 20), dp(activity, 20)).apply {
                marginStart = dp(activity, 8)
            }
            row.addView(check)
        }

        row.setOnClickListener {
            if (item.enabled)
                onClick()
        }
        val longClick = onLongClick
        if (longClick != null) {
            row.setOnLongClickListener {
                if (!item.enabled) false else longClick()
            }
        }
        return row
    }

    /**
     * B9b: заголовок секции в поисковой шторке вкладок (закреплённые / имя группы / остальные).
     * Тот же стиль, что у заголовка шторки, но с отступом сверху — отделяет одну секцию от другой.
     */
    private fun sectionHeader(activity: Activity, label: String): TextView =
        TextView(activity).apply {
            text = label
            setTextColor(activity.palette.dim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            letterSpacing = 0.08f
            isAllCaps = true
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 2))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }

    /**
     * PW-145: [bodyMonospace] = true — тело шторки моноширинным шрифтом и выделяемым текстом
     * (показ сгенерированного пароля, чтобы символы не путались в пропорциональном шрифте).
     * Параметр добавлен в конец перед onPick с default-значением; существующие вызовы не меняются.
     */
    fun sheet(
        activity: Activity,
        title: String?,
        items: List<Item>,
        onLongPick: ((Int) -> Unit)? = null,
        onDismiss: (() -> Unit)? = null,
        body: String? = null,
        bodyMonospace: Boolean = false,
        onPick: (Int) -> Unit,
    ) {
        var picked = false

        // Activity уже уходит — показывать окно нельзя (BadTokenException).
        if (activity.isFinishing || activity.isDestroyed)
            return
        dismissCurrent()
        val dialog = Dialog(activity, ThemeHelper.sheetThemeRes(activity))
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(activity, 20).toFloat()
                setColor(activity.palette.sheet)
                setStroke(dp(activity, 1), activity.palette.line)
            }
            setPadding(dp(activity, 6), dp(activity, 8), dp(activity, 6), dp(activity, 8))
        }

        if (title != null) {
            root.addView(TextView(activity).apply {
                text = title
                setTextColor(activity.palette.dim)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                letterSpacing = 0.06f
                isAllCaps = true
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 6))
            })
        }
        if (body != null) {
            root.addView(TextView(activity).apply {
                text = body
                setTextColor(activity.palette.text)
                if (bodyMonospace) {
                    // PW-145: пароль показываем моноширинным и выделяемым (можно перечитать/скопировать).
                    typeface = Typeface.MONOSPACE
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                    setTextIsSelectable(true)
                } else {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                }
                setPadding(dp(activity, 12), dp(activity, 2), dp(activity, 12), dp(activity, 10))
            })
        }

        items.forEachIndexed { index, item ->
            val row = buildRow(
                activity,
                item,
                onClick = {
                    picked = true
                    dialog.dismiss()
                    onPick(index)
                },
                onLongClick = onLongPick?.let { longPick ->
                    {
                        dialog.dismiss()
                        longPick.invoke(index)
                        true
                    }
                },
            )
            root.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }

        // Длинные списки (история, закладки) и крупный системный шрифт легко делают шторку выше
        // экрана — тогда последние пункты недостижимы. Кладём содержимое в прокрутку и ограничиваем
        // высоту окна: короткие шторки остаются по содержимому, длинные прокручиваются.
        val scroll = ScrollView(activity).apply {
            isFillViewport = true
            addView(root)
        }
        dialog.setContentView(scroll)
        dialog.window?.let { window ->
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val metrics = activity.resources.displayMetrics
            val widthLimit = metrics.widthPixels - dp(activity, 20)
            val heightLimit = (metrics.heightPixels * 0.85f).toInt()
            root.measure(
                View.MeasureSpec.makeMeasureSpec(widthLimit, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.AT_MOST)
            )
            val desiredHeight = root.measuredHeight + dp(activity, 16)
            // 0.5.10-порт вкладок: короткие шторки упирались нижним пунктом в системную полосу
            // жестов (например «…» свитчера: «Закрыть все вкладки» / «Новая группа…» — второй
            // пункт оказывался под навигацией и не нажимался). Поднимаем окно на высоту
            // нижнего inset навигации: высота окна += inset, нижний отступ = inset + 8dp.
            val navBottom = try {
                activity.window.decorView.rootWindowInsets
                    ?.getInsets(android.view.WindowInsets.Type.navigationBars())?.bottom ?: 0
            } catch (_: Throwable) {
                0
            }
            // Если по каким-то причинам измерить не удалось, отдаём высоту окну как есть.
            val layoutHeight = if (desiredHeight <= dp(activity, 32)) ViewGroup.LayoutParams.WRAP_CONTENT else minOf(desiredHeight, heightLimit) + navBottom
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, layoutHeight)
            window.setGravity(Gravity.BOTTOM)
            window.setDimAmount(0.6f)
            window.decorView.setPadding(dp(activity, 10), 0, dp(activity, 10), maxOf(dp(activity, 10), navBottom + dp(activity, 8)))
        }
        dialog.setOnDismissListener {
            if (currentDialog === dialog)
                currentDialog = null
            // Закрыли тапом мимо окна: страница ждёт ответа, поэтому сообщаем об отмене.
            if (!picked)
                onDismiss?.invoke()
        }
        currentDialog = dialog
        dialog.show()
    }

    /**
     * B9a: шторка с живым поиском (вкладки). Сверху — поле ввода с кнопкой очистки, ниже — строки.
     * [rowsFor] вызывается на каждое изменение запроса и возвращает строки для показа; пустой запрос —
     * полный список. Если строк нет — показывается заглушка [emptyTitle] / [emptyBody].
     *
     * [onPick] и [onLongPick] получают индекс в списке, который [rowsFor] вернул последним, то есть
     * индекс строки на экране (при поиске он не совпадает с индексом вкладки в tabs — вызывающий
     * код сам переводит его в исходную вкладку).
     *
     * B9b: [sectionFor] (необязательный) возвращает заголовок секции для строки с тем же индексом
     * или null — без заголовка. Заголовок рисуется перед первой строкой секции и при смене
     * заголовка; индексы [onPick]/[onLongPick] по-прежнему считаются только по строкам [rowsFor].
     */
    fun searchSheet(
        activity: Activity,
        title: String?,
        searchHint: String,
        emptyTitle: String,
        emptyBody: String?,
        clearDescription: String,
        rowsFor: (String) -> List<Item>,
        onPick: (Int) -> Unit,
        onLongPick: ((Int) -> Unit)? = null,
        sectionFor: ((Int) -> String?)? = null,
        footer: String? = null,
    ) {
        // Activity уже уходит — показывать окно нельзя (BadTokenException).
        if (activity.isFinishing || activity.isDestroyed)
            return
        dismissCurrent()
        val dialog = Dialog(activity, ThemeHelper.sheetThemeRes(activity))
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(activity, 20).toFloat()
                setColor(activity.palette.sheet)
                setStroke(dp(activity, 1), activity.palette.line)
            }
            setPadding(dp(activity, 6), dp(activity, 8), dp(activity, 6), dp(activity, 8))
        }

        if (title != null) {
            root.addView(TextView(activity).apply {
                text = title
                setTextColor(activity.palette.dim)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                letterSpacing = 0.06f
                isAllCaps = true
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 6))
            })
        }

        // Поле поиска в стиле полей PasswordsActivity/SitePermissionsActivity; фон — palette.field,
        // чтобы поле читалось на фоне шторки (palette.sheet).
        val searchInput = EditText(activity).apply {
            hint = searchHint
            setHintTextColor(activity.palette.dim)
            setTextColor(activity.palette.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            background = GradientDrawable().apply {
                cornerRadius = dp(activity, 14).toFloat()
                setColor(activity.palette.field)
                setStroke(dp(activity, 1), activity.palette.line)
            }
            setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 12), dp(activity, 12))
            setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0)
            compoundDrawablePadding = dp(activity, 8)
            setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(activity.palette.dim))
            contentDescription = searchHint
        }
        val clearButton = ImageView(activity).apply {
            setImageResource(R.drawable.ic_close)
            setColorFilter(activity.palette.dim)
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = activity.getDrawable(R.drawable.sheet_row_bg)
            setPadding(dp(activity, 10), dp(activity, 10), dp(activity, 10), dp(activity, 10))
            contentDescription = clearDescription
            visibility = View.GONE
            isClickable = true
            setOnClickListener {
                searchInput.setText("")
                searchInput.requestFocus()
                searchInput.setSelection(0)
            }
        }
        val searchRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 10), dp(activity, 4), dp(activity, 10), dp(activity, 4))
        }
        searchRow.addView(searchInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        searchRow.addView(
            clearButton,
            LinearLayout.LayoutParams(dp(activity, 40), dp(activity, 40)).apply { marginStart = dp(activity, 6) },
        )
        root.addView(searchRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ))

        // Список строк перестраивается на каждый ввод; заглушка «ничего не найдено» — отдельным блоком.
        val listContainer = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        root.addView(listContainer, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ))
        val emptyView = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(activity, 20), dp(activity, 24), dp(activity, 20), dp(activity, 26))
            visibility = View.GONE
            addView(ImageView(activity).apply {
                setImageResource(R.drawable.ic_search)
                setColorFilter(activity.palette.dim)
                alpha = 0.7f
                layoutParams = LinearLayout.LayoutParams(dp(activity, 36), dp(activity, 36))
            })
            addView(TextView(activity).apply {
                text = emptyTitle
                setTextColor(activity.palette.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                gravity = Gravity.CENTER
                setPadding(0, dp(activity, 10), 0, 0)
            })
            if (!emptyBody.isNullOrEmpty()) {
                addView(TextView(activity).apply {
                    text = emptyBody
                    setTextColor(activity.palette.dim)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(activity, 6), 0, 0)
                })
            }
        }
        root.addView(emptyView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ))

        // 0.5.10: необязательное предупреждение под списком (например, о блокирующих DNS-пресетах).
        // Живёт вне прокручиваемого списка, поэтому видно и при поиске.
        if (!footer.isNullOrEmpty()) {
            root.addView(TextView(activity).apply {
                text = footer
                setTextColor(activity.palette.dim)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setLineSpacing(dp(activity, 2).toFloat(), 1f)
                setPadding(dp(activity, 16), dp(activity, 8), dp(activity, 16), dp(activity, 12))
            }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ))
        }

        // Та же прокрутка и тот же расчёт высоты, что у sheet(): длинный список не вылезает за экран.
        val scroll = ScrollView(activity).apply {
            isFillViewport = true
            addView(root)
        }
        dialog.setContentView(scroll)

        val metrics = activity.resources.displayMetrics
        val widthLimit = metrics.widthPixels - dp(activity, 20)
        val heightLimit = (metrics.heightPixels * 0.85f).toInt()
        // С открытой клавиатурой шторка поднимается к верху. Высота клавиатуры у Gboard ~35–45%
        // экрана; под содержимое оставляем не больше 48% экрана — список прокручивается и не уходит
        // под клавиатуру. Окно с gravity TOP начинается от y=0 и получает сверху inset статус-бара:
        // его прибавляем к высоте окна, иначе содержимое обрезается на высоту статус-бара (проверено
        // на Moto: inset 115 px, без добавки строка с адресом обрезалась снизу).
        val focusedContentLimit = (metrics.heightPixels * 0.48f).toInt()
        val statusBarInset = activity.window.decorView.rootWindowInsets
            ?.getInsets(android.view.WindowInsets.Type.statusBars())?.top ?: 0

        // Высота окна следует за содержимым: при поиске строк становится меньше — шторка схлопывается,
        // а не остаётся высоким пустым прямоугольником; с клавиатурой — не выше focusedContentLimit.
        fun updateWindowHeight() {
            if (!dialog.isShowing)
                return
            val window = dialog.window ?: return
            val focused = searchInput.hasFocus()
            root.measure(
                View.MeasureSpec.makeMeasureSpec(widthLimit, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.AT_MOST),
            )
            val contentHeight = root.measuredHeight + dp(activity, 16)
            // Если по каким-то причинам измерить не удалось, отдаём высоту окну как есть.
            val height = if (root.measuredHeight <= dp(activity, 32)) {
                ViewGroup.LayoutParams.WRAP_CONTENT
            } else if (focused) {
                minOf(contentHeight, focusedContentLimit) + statusBarInset
            } else {
                minOf(contentHeight, heightLimit)
            }
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, height)
        }

        fun refresh() {
            val query = searchInput.text?.toString().orEmpty()
            val rows = rowsFor(query)
            listContainer.removeAllViews()
            // B9b: заголовок секции перед первой строкой секции (и при смене заголовка).
            // null — строка без заголовка; после null следующий заголовок рисуется заново.
            var lastSection: String? = null
            rows.forEachIndexed { index, item ->
                val section = sectionFor?.invoke(index)
                if (section != lastSection) {
                    lastSection = section
                    if (section != null)
                        listContainer.addView(sectionHeader(activity, section), LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ))
                }
                val row = buildRow(
                    activity,
                    item,
                    onClick = {
                        dialog.dismiss()
                        onPick(index)
                    },
                    onLongClick = onLongPick?.let { longPick ->
                        {
                            dialog.dismiss()
                            longPick.invoke(index)
                            true
                        }
                    },
                )
                listContainer.addView(row, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ))
            }
            val empty = rows.isEmpty()
            listContainer.visibility = if (empty) View.GONE else View.VISIBLE
            emptyView.visibility = if (empty) View.VISIBLE else View.GONE
            clearButton.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
            updateWindowHeight()
        }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                refresh()
                scroll.scrollTo(0, 0)
            }
        })

        // Клавиатура не должна прятать шторку: при фокусе в поле поиска поднимаем окно к верху
        // (тот же приём, что в colorPicker / PasswordsActivity), без фокуса возвращаем к низу.
        searchInput.setOnFocusChangeListener { _, hasFocus ->
            if (!dialog.isShowing)
                return@setOnFocusChangeListener
            val window = dialog.window ?: return@setOnFocusChangeListener
            window.setGravity(if (hasFocus) Gravity.TOP or Gravity.CENTER_HORIZONTAL else Gravity.BOTTOM)
            updateWindowHeight()
        }
        searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
                imm?.hideSoftInputFromWindow(searchInput.windowToken, 0)
                searchInput.clearFocus()
                true
            } else {
                false
            }
        }

        refresh()
        dialog.window?.let { window ->
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            root.measure(
                View.MeasureSpec.makeMeasureSpec(widthLimit, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.AT_MOST),
            )
            val desiredHeight = root.measuredHeight + dp(activity, 16)
            // Если по каким-то причинам измерить не удалось, отдаём высоту окну как есть.
            val layoutHeight = if (desiredHeight <= dp(activity, 32)) ViewGroup.LayoutParams.WRAP_CONTENT else minOf(desiredHeight, heightLimit)
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, layoutHeight)
            window.setGravity(Gravity.BOTTOM)
            window.setDimAmount(0.6f)
            window.setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN or
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED
            )
            window.decorView.setPadding(dp(activity, 10), 0, dp(activity, 10), dp(activity, 10))
        }
        dialog.setOnDismissListener {
            if (currentDialog === dialog)
                currentDialog = null
        }
        currentDialog = dialog
        dialog.show()
    }

    /**
     * B9b: шторка ввода одной строки (название группы вкладок). В отличие от [prompt] (AlertDialog
     * для JS prompt, у которого поле сливалось с тёмным фоном) поле здесь в стиле Lucent — pill
     * palette.field с видимыми текстом и подсказкой, как у поиска вкладок. Пока поле в фокусе,
     * шторка поднимается к верху и получает inset статус-бара, чтобы клавиатура не прятала ввод.
     *
     * [onResult] вызывается один раз: введённый текст по «Сохранить»/IME Done или null при отмене
     * и закрытии шторки. Чистит и проверяет строку вызывающий код (TabGroups.cleanName).
     */
    fun inputSheet(
        activity: Activity,
        title: String,
        hint: String,
        defaultText: String,
        positive: String,
        onResult: (String?) -> Unit,
    ) {
        if (activity.isFinishing || activity.isDestroyed)
            return
        dismissCurrent()
        val dialog = Dialog(activity, ThemeHelper.sheetThemeRes(activity))
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(activity, 20).toFloat()
                setColor(activity.palette.sheet)
                setStroke(dp(activity, 1), activity.palette.line)
            }
            setPadding(dp(activity, 6), dp(activity, 8), dp(activity, 6), dp(activity, 8))
        }
        root.addView(TextView(activity).apply {
            text = title
            setTextColor(activity.palette.dim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            letterSpacing = 0.06f
            isAllCaps = true
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 6))
        })
        val input = EditText(activity).apply {
            setHint(hint)
            setHintTextColor(activity.palette.dim)
            setTextColor(activity.palette.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            setText(defaultText)
            setSelection(defaultText.length)
            background = GradientDrawable().apply {
                cornerRadius = dp(activity, 14).toFloat()
                setColor(activity.palette.field)
                setStroke(dp(activity, 1), activity.palette.line)
            }
            setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 12), dp(activity, 12))
            contentDescription = hint
        }
        val inputRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 10), dp(activity, 4), dp(activity, 10), dp(activity, 6))
        }
        inputRow.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(inputRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ))

        var answered = false
        fun finish(value: String?) {
            if (answered)
                return
            answered = true
            try {
                dialog.dismiss()
            } catch (_: Exception) {
            }
            onResult(value)
        }

        root.addView(
            buildRow(
                activity,
                Item(title = positive, iconRes = R.drawable.ic_check, accent = true),
                onClick = { finish(input.text?.toString().orEmpty()) },
            ),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        root.addView(
            buildRow(
                activity,
                Item(title = activity.getString(R.string.action_cancel), iconRes = R.drawable.ic_close),
                onClick = { finish(null) },
            ),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )

        val scroll = ScrollView(activity).apply {
            isFillViewport = true
            addView(root)
        }
        dialog.setContentView(scroll)

        val metrics = activity.resources.displayMetrics
        val widthLimit = metrics.widthPixels - dp(activity, 20)
        val heightLimit = (metrics.heightPixels * 0.85f).toInt()
        val statusBarInset = activity.window.decorView.rootWindowInsets
            ?.getInsets(android.view.WindowInsets.Type.statusBars())?.top ?: 0

        fun updateWindowHeight() {
            if (!dialog.isShowing)
                return
            val window = dialog.window ?: return
            val focused = input.hasFocus()
            root.measure(
                View.MeasureSpec.makeMeasureSpec(widthLimit, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.AT_MOST),
            )
            val contentHeight = root.measuredHeight + dp(activity, 16)
            val height = if (root.measuredHeight <= dp(activity, 32)) {
                ViewGroup.LayoutParams.WRAP_CONTENT
            } else if (focused) {
                minOf(contentHeight, heightLimit) + statusBarInset
            } else {
                minOf(contentHeight, heightLimit)
            }
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, height)
        }

        input.setOnFocusChangeListener { _, hasFocus ->
            if (!dialog.isShowing)
                return@setOnFocusChangeListener
            val window = dialog.window ?: return@setOnFocusChangeListener
            window.setGravity(if (hasFocus) Gravity.TOP or Gravity.CENTER_HORIZONTAL else Gravity.BOTTOM)
            updateWindowHeight()
        }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                finish(input.text?.toString().orEmpty())
                true
            } else {
                false
            }
        }

        dialog.window?.let { window ->
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            root.measure(
                View.MeasureSpec.makeMeasureSpec(widthLimit, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.AT_MOST),
            )
            val desiredHeight = root.measuredHeight + dp(activity, 16)
            val layoutHeight = if (desiredHeight <= dp(activity, 32)) ViewGroup.LayoutParams.WRAP_CONTENT else minOf(desiredHeight, heightLimit)
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, layoutHeight)
            window.setGravity(Gravity.BOTTOM)
            window.setDimAmount(0.6f)
            window.setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN or
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
            )
            window.decorView.setPadding(dp(activity, 10), 0, dp(activity, 10), dp(activity, 10))
        }
        dialog.setOnDismissListener {
            if (currentDialog === dialog)
                currentDialog = null
            // Закрыли кнопкой «назад» или программно — ответ всё равно должен прийти (null, если ещё не ответили).
            finish(null)
        }
        currentDialog = dialog
        dialog.show()
        // Фокус и клавиатура после show: до показа у окна ещё нет token для showSoftInput.
        dialog.window?.decorView?.post {
            input.requestFocus()
            input.setSelection(input.text?.length ?: 0)
            val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
            imm?.showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        }
    }

    /** W1: поле формы для [formSheet]: подпись, подсказка, начальное значение; [uri] — клавиатура URL. */
    data class Field(
        val label: String,
        val hint: String,
        val value: String,
        val uri: Boolean = false,
    )

    /**
     * W1: шторка с несколькими однострочными полями в стиле Lucent (например «Название» и «URL»
     * закладки). [onSubmit] вызывается по «Сохранить»/IME Done с текущими значениями: непустая
     * строка — показывается как ошибка под полями, шторка остаётся открытой; null — закрывается.
     * Отмена/закрытие шторки — без вызова [onSubmit]. Поля не сбрасываются при ошибке.
     */
    fun formSheet(
        activity: Activity,
        title: String,
        fields: List<Field>,
        positive: String,
        onSubmit: (List<String>) -> String?,
    ) {
        if (activity.isFinishing || activity.isDestroyed)
            return
        dismissCurrent()
        val dialog = Dialog(activity, ThemeHelper.sheetThemeRes(activity))
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(activity, 20).toFloat()
                setColor(activity.palette.sheet)
                setStroke(dp(activity, 1), activity.palette.line)
            }
            setPadding(dp(activity, 6), dp(activity, 8), dp(activity, 6), dp(activity, 8))
        }
        root.addView(TextView(activity).apply {
            text = title
            setTextColor(activity.palette.dim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            letterSpacing = 0.06f
            isAllCaps = true
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 6))
        })
        val inputs = ArrayList<EditText>()
        fields.forEachIndexed { index, field ->
            root.addView(TextView(activity).apply {
                text = field.label
                setTextColor(activity.palette.dim)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setPadding(dp(activity, 16), dp(activity, 6), dp(activity, 16), dp(activity, 2))
            })
            val input = EditText(activity).apply {
                setHint(field.hint)
                setHintTextColor(activity.palette.dim)
                setTextColor(activity.palette.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                isSingleLine = true
                inputType = if (field.uri) {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                } else {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                }
                imeOptions = if (index == fields.lastIndex) {
                    android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                } else {
                    android.view.inputmethod.EditorInfo.IME_ACTION_NEXT
                }
                setText(field.value)
                setSelection(field.value.length)
                background = GradientDrawable().apply {
                    cornerRadius = dp(activity, 14).toFloat()
                    setColor(activity.palette.field)
                    setStroke(dp(activity, 1), activity.palette.line)
                }
                setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 12), dp(activity, 12))
                contentDescription = field.label
            }
            inputs.add(input)
            val inputRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(activity, 10), dp(activity, 2), dp(activity, 10), dp(activity, 6))
            }
            inputRow.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            root.addView(inputRow, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ))
        }
        val error = TextView(activity).apply {
            val dark = android.graphics.Color.luminance(activity.palette.bg) < 0.5f
            setTextColor(if (dark) 0xFFFF6B6B.toInt() else 0xFFC62828.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setLineSpacing(0f, 1.15f)
            setPadding(dp(activity, 16), dp(activity, 2), dp(activity, 16), dp(activity, 4))
            visibility = View.GONE
        }
        root.addView(error, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ))

        var answered = false
        fun finish() {
            if (answered)
                return
            answered = true
            try {
                dialog.dismiss()
            } catch (_: Exception) {
            }
        }
        fun submit() {
            if (answered)
                return
            val values = inputs.map { it.text?.toString().orEmpty() }
            val message = onSubmit(values)
            if (message == null) {
                finish()
            } else {
                error.text = message
                error.visibility = View.VISIBLE
                // Ошибка добавляет строку в шторку — пересчитываем высоту окна, чтобы строка ошибки
                // и кнопки «Сохранить»/«Отмена» оставались видны (а не уезжали под край окна).
                error.post {
                    if (!dialog.isShowing)
                        return@post
                    val m = activity.resources.displayMetrics
                    val wl = m.widthPixels - dp(activity, 20)
                    val hl = (m.heightPixels * 0.85f).toInt()
                    val sb = activity.window.decorView.rootWindowInsets
                        ?.getInsets(android.view.WindowInsets.Type.statusBars())?.top ?: 0
                    root.measure(
                        View.MeasureSpec.makeMeasureSpec(wl, View.MeasureSpec.AT_MOST),
                        View.MeasureSpec.makeMeasureSpec(m.heightPixels, View.MeasureSpec.AT_MOST),
                    )
                    val focused = inputs.any { it.hasFocus() }
                    val height = minOf(root.measuredHeight + dp(activity, 16), hl) + if (focused) sb else 0
                    dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, height)
                }
            }
        }

        root.addView(
            buildRow(
                activity,
                Item(title = positive, iconRes = R.drawable.ic_check, accent = true),
                onClick = { submit() },
            ),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        root.addView(
            buildRow(
                activity,
                Item(title = activity.getString(R.string.action_cancel), iconRes = R.drawable.ic_close),
                onClick = { finish() },
            ),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )

        val scroll = ScrollView(activity).apply {
            isFillViewport = true
            addView(root)
        }
        dialog.setContentView(scroll)

        val metrics = activity.resources.displayMetrics
        val widthLimit = metrics.widthPixels - dp(activity, 20)
        val heightLimit = (metrics.heightPixels * 0.85f).toInt()
        val statusBarInset = activity.window.decorView.rootWindowInsets
            ?.getInsets(android.view.WindowInsets.Type.statusBars())?.top ?: 0

        fun updateWindowHeight() {
            if (!dialog.isShowing)
                return
            val window = dialog.window ?: return
            val focused = inputs.any { it.hasFocus() }
            root.measure(
                View.MeasureSpec.makeMeasureSpec(widthLimit, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.AT_MOST),
            )
            val contentHeight = root.measuredHeight + dp(activity, 16)
            val height = if (root.measuredHeight <= dp(activity, 32)) {
                ViewGroup.LayoutParams.WRAP_CONTENT
            } else if (focused) {
                minOf(contentHeight, heightLimit) + statusBarInset
            } else {
                minOf(contentHeight, heightLimit)
            }
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, height)
        }

        for ((index, input) in inputs.withIndex()) {
            input.setOnFocusChangeListener { _, hasFocus ->
                if (!dialog.isShowing)
                    return@setOnFocusChangeListener
                val window = dialog.window ?: return@setOnFocusChangeListener
                window.setGravity(if (hasFocus) Gravity.TOP or Gravity.CENTER_HORIZONTAL else Gravity.BOTTOM)
                updateWindowHeight()
            }
            if (index == inputs.lastIndex) {
                input.setOnEditorActionListener { _, actionId, _ ->
                    if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                        submit()
                        true
                    } else {
                        false
                    }
                }
            }
        }

        dialog.window?.let { window ->
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            root.measure(
                View.MeasureSpec.makeMeasureSpec(widthLimit, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.AT_MOST),
            )
            val desiredHeight = root.measuredHeight + dp(activity, 16)
            val layoutHeight = if (desiredHeight <= dp(activity, 32)) ViewGroup.LayoutParams.WRAP_CONTENT else minOf(desiredHeight, heightLimit)
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, layoutHeight)
            window.setGravity(Gravity.BOTTOM)
            window.setDimAmount(0.6f)
            window.setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN or
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
            )
            window.decorView.setPadding(dp(activity, 10), 0, dp(activity, 10), dp(activity, 10))
        }
        dialog.setOnDismissListener {
            if (currentDialog === dialog)
                currentDialog = null
            finish()
        }
        currentDialog = dialog
        dialog.show()
        dialog.window?.decorView?.post {
            val first = inputs.firstOrNull() ?: return@post
            first.requestFocus()
            first.setSelection(first.text?.length ?: 0)
            val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
            imm?.showSoftInput(first, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        }
    }

    /**
     * Окно с изменениями версии (обновление или «что нового» после установки): заголовок,
     * прокручиваемый список пунктов и действия. onSite = null — ссылки на сайт нет.
     */
    /**
     * Лёгкий markdown для строк «Что нового»/changelog: `**жирный**`, `` `код` `` (моноширинный),
     * `*курсив*`; допустимы вложения (`**`код`**` → жирный моноширинный). Строка без разметки
     * возвращается как есть (обычный String — вид не меняется); незакрытые маркеры остаются текстом.
     */
    internal fun changelogMarkdown(text: String): CharSequence {
        if (text.indexOf('*') < 0 && text.indexOf('`') < 0)
            return text
        val out = android.text.SpannableStringBuilder()
        appendChangelogInline(out, text, code = false)
        return out
    }

    /** Строка списка: маркер «•  » без разметки, дальше — markdown-текст строки. */
    internal fun changelogBullet(line: String): CharSequence {
        val markdown = changelogMarkdown(line)
        if (markdown is String)
            return "•  $line"
        return android.text.SpannableStringBuilder("•  ").append(markdown)
    }

    private fun appendChangelogInline(
        out: android.text.SpannableStringBuilder,
        text: String,
        code: Boolean,
    ) {
        val n = text.length
        var i = 0
        while (i < n) {
            val c = text[i]
            // `код` — моноширинный; внутри кода разметка не разбирается.
            if (!code && c == '`') {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    val start = out.length
                    appendChangelogInline(out, text.substring(i + 1, end), code = true)
                    if (out.length > start)
                        out.setSpan(
                            android.text.style.TypefaceSpan(android.graphics.Typeface.MONOSPACE),
                            start,
                            out.length,
                            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                        )
                    i = end + 1
                    continue
                }
            }
            // **жирный**
            if (!code && c == '*' && i + 1 < n && text[i + 1] == '*') {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    val start = out.length
                    appendChangelogInline(out, text.substring(i + 2, end), code = false)
                    if (out.length > start)
                        out.setSpan(
                            android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                            start,
                            out.length,
                            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                        )
                    i = end + 2
                    continue
                }
            }
            // *курсив*: закрывающая * не должна быть частью ** (вложенный жирный внутри курсива
            // пропускаем как пару, а не как закрывающую).
            if (!code && c == '*' && i + 1 < n && text[i + 1] != '*') {
                var j = i + 1
                var end = -1
                while (j < n) {
                    if (text[j] == '*') {
                        if (j + 1 < n && text[j + 1] == '*') {
                            j += 2
                            continue
                        }
                        end = j
                        break
                    }
                    j++
                }
                if (end > i + 1) {
                    val start = out.length
                    appendChangelogInline(out, text.substring(i + 1, end), code = false)
                    if (out.length > start)
                        out.setSpan(
                            android.text.style.StyleSpan(android.graphics.Typeface.ITALIC),
                            start,
                            out.length,
                            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                        )
                    i = end + 1
                    continue
                }
            }
            out.append(c)
            i++
        }
    }

    fun changelogSheet(
        activity: Activity,
        title: String?,
        subtitle: String?,
        lines: List<String>,
        primary: String?,
        later: String,
        site: String? = null,
        onPrimary: (() -> Unit)? = null,
        onSite: (() -> Unit)? = null,
    ) {
        if (activity.isFinishing || activity.isDestroyed)
            return
        dismissCurrent()
        val dialog = Dialog(activity, ThemeHelper.sheetThemeRes(activity))
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(activity, 20).toFloat()
                setColor(activity.palette.sheet)
                setStroke(dp(activity, 1), activity.palette.line)
            }
            setPadding(dp(activity, 6), dp(activity, 8), dp(activity, 6), dp(activity, 8))
        }

        if (title != null) {
            root.addView(TextView(activity).apply {
                text = title
                setTextColor(activity.palette.dim)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                letterSpacing = 0.06f
                isAllCaps = true
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 6))
            })
        }

        if (subtitle != null) {
            root.addView(TextView(activity).apply {
                text = subtitle
                setTextColor(activity.palette.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setPadding(dp(activity, 12), dp(activity, 4), dp(activity, 12), dp(activity, 10))
            })
        }

        if (lines.isNotEmpty()) {
            val bullets = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            lines.forEach { line ->
                bullets.addView(TextView(activity).apply {
                    text = changelogBullet(line)
                    setTextColor(activity.palette.text)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setLineSpacing(dp(activity, 2).toFloat(), 1f)
                    setPadding(dp(activity, 12), dp(activity, 4), dp(activity, 12), dp(activity, 4))
                })
            }
            root.addView(bullets, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }

        fun addActionRow(label: String, accent: Boolean, iconRes: Int, onClick: () -> Unit) {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                background = activity.getDrawable(R.drawable.sheet_row_bg)
                isClickable = true
                setPadding(dp(activity, 12), dp(activity, 15), dp(activity, 12), dp(activity, 15))
                setOnClickListener { dialog.dismiss(); onClick() }
            }
            row.addView(ImageView(activity).apply {
                setImageResource(iconRes)
                setColorFilter(if (accent) activity.palette.accent else activity.palette.text)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }, LinearLayout.LayoutParams(dp(activity, 20), dp(activity, 20)).apply { marginEnd = dp(activity, 8) })
            row.addView(TextView(activity).apply {
                text = label
                setTextColor(if (accent) activity.palette.accent else activity.palette.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                if (accent)
                    setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            })
            root.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }

        if (primary != null)
            addActionRow(primary, true, R.drawable.ic_download) { onPrimary?.invoke() }
        if (site != null && onSite != null)
            addActionRow(site, false, R.drawable.ic_globe) { onSite.invoke() }
        addActionRow(later, false, R.drawable.ic_close) { }

        val scroll = ScrollView(activity).apply { addView(root) }
        dialog.setContentView(scroll)
        dialog.window?.let { window ->
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val metrics = activity.resources.displayMetrics
            val widthLimit = metrics.widthPixels - dp(activity, 20)
            val heightLimit = (metrics.heightPixels * 0.85f).toInt()
            root.measure(
                View.MeasureSpec.makeMeasureSpec(widthLimit, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.AT_MOST)
            )
            val desiredHeight = root.measuredHeight + dp(activity, 16)
            val layoutHeight = if (desiredHeight <= dp(activity, 32))
                ViewGroup.LayoutParams.WRAP_CONTENT
            else
                minOf(desiredHeight, heightLimit)
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, layoutHeight)
            window.setGravity(Gravity.BOTTOM)
            window.setDimAmount(0.6f)
            window.decorView.setPadding(dp(activity, 10), 0, dp(activity, 10), dp(activity, 10))
        }
        dialog.setOnDismissListener {
            if (currentDialog === dialog)
                currentDialog = null
        }
        currentDialog = dialog
        dialog.show()
    }

    /** Ввод строки для JS prompt: возвращает текст или null, если пользователь отменил. */
    fun prompt(
        activity: Activity,
        title: String?,
        message: String,
        defaultText: String,
        onResult: (String?) -> Unit,
    ) {
        if (activity.isFinishing || activity.isDestroyed)
            return
        val input = android.widget.EditText(activity).apply {
            setText(defaultText)
            setSelection(defaultText.length)
            setSingleLine()
            setTextColor(activity.palette.text)
            setHintTextColor(activity.palette.dim)
        }
        val padding = dp(activity, 16)
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, dp(activity, 8), padding, 0)
            if (message.isNotEmpty())
                addView(TextView(activity).apply {
                    text = message
                    setTextColor(activity.palette.text)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    setPadding(0, 0, 0, dp(activity, 8))
                })
            addView(input)
        }
        var answered = false
        fun finish(value: String?) {
            if (answered)
                return
            answered = true
            onResult(value)
        }
        val dialog = android.app.AlertDialog.Builder(activity)
            .setTitle(title ?: activity.getString(R.string.app_name))
            .setView(container)
            .setPositiveButton(android.R.string.ok) { _, _ -> finish(input.text.toString()) }
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish(null) }
            .setOnCancelListener { finish(null) }
            .create()
        currentDialog = dialog
        dialog.setOnDismissListener {
            if (currentDialog === dialog)
                currentDialog = null
            // Закрыли программно (например, страница ушла): ответить всё равно нужно.
            finish(null)
        }
        dialog.show()
        // Курсор в конец значения: иначе ввод с клавиатуры попадает перед текстом по умолчанию.
        dialog.window?.decorView?.post {
            input.requestFocus()
            input.setSelection(input.text.length)
        }
    }

    fun confirm(activity: Activity, title: String, message: String, positive: String, onPositive: () -> Unit) {
        sheet(
            activity,
            null,
            listOf(
                Item(title = title, subtitle = message, iconRes = R.drawable.ic_info),
                Item(title = positive, accent = true, iconRes = R.drawable.ic_check),
                Item(title = activity.getString(R.string.action_cancel), iconRes = R.drawable.ic_close),
            )
        ) { index ->
            if (index == 1)
                onPositive()
        }
    }


    // 116: Transsion (Tecno/Infinix/itel) — один раз при первом запуске показываем шторку
    // «фоновая работа»: автозапуск + батарея, иначе вкладки умирают в фоне.
    fun isTranssion(): Boolean {
        val m = android.os.Build.MANUFACTURER?.uppercase() ?: ""
        val b = android.os.Build.BRAND?.uppercase() ?: ""
        return m.contains("TECNO") || m.contains("INFINIX") || m.contains("ITEL") ||
            b.contains("TECNO") || b.contains("INFINIX") || b.contains("ITEL")
    }

    private fun startActivitySafe(activity: Activity, intent: Intent) {
        if (activity.isFinishing || activity.isDestroyed)
            return
        try {
            activity.startActivity(intent)
        } catch (error: ActivityNotFoundException) {
            android.util.Log.w("Ladybird", "bg prompt: нет экрана для intent $intent")
        }
    }

    /** Экран автозапуска Tecno с цепочкой запасных вариантов (проверено на Tecno KL7). */
    fun autostartIntent(context: Context): Intent {
        val pkg = context.packageName
        val candidates = listOf(
            ComponentName("com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity"),
            ComponentName("com.transsion.security", "com.transsion.security.autostart.AutoStartActivity"),
            ComponentName("com.transsion.powerkeeper", "com.transsion.powerkeeper.ui.HiddenAppsActivity"),
        )
        for (cn in candidates) {
            try {
                val intent = Intent().setComponent(cn)
                if (intent.resolveActivity(context.packageManager) != null)
                    return intent
            } catch (_: Exception) {
            }
        }
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
    }

    /** Экран «работа без ограничений батареи»: REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
     * (объявлен в манифесте — нормальное разрешение, диалога в рантайме нет), запасные
     * варианты — общий список игнорирования батареи и экран «О приложении». */
    fun batteryIntent(context: Context): Intent {
        val pkg = context.packageName
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$pkg"))
            if (intent.resolveActivity(context.packageManager) != null)
                return intent
        } catch (_: Exception) {
        }
        try {
            val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            if (intent.resolveActivity(context.packageManager) != null)
                return intent
        } catch (_: Exception) {
        }
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
    }

    /** Шторка «фоновая работа» — тот же LucentDialogs.sheet, что и для crash sheet
     * (handlePageProcessDied): акцентный пункт + подпись, «Не сейчас» просто закрывает. */
    /** Экран с тумблерами «Другие настройки энергосбережения» (Tecno batterylab, найден на KL7). */
    fun powersaveIntent(context: Context): Intent {
        val pkg = context.packageName
        val candidates = listOf(
            ComponentName("com.transsion.batterylab", "com.android.settings.batterysave.BatteryLab\$TranOtherPowerSaveSettingsActivity"),
            ComponentName("com.transsion.batterylab", "com.android.settings.batterysave.BatteryLab\$TranPowerSaveModeActivity"),
        )
        for (cn in candidates) {
            try {
                val intent = Intent().setComponent(cn)
                if (intent.resolveActivity(context.packageManager) != null)
                    return intent
            } catch (_: Exception) {
            }
        }
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
    }

    /** Живой статус строки шторки «фоновая работа»: читаем системное состояние в момент показа. */
    private fun bgCheckState(activity: Activity, index: Int): CheckState? {
        return when (index) {
            // 1) Автозапуск Tecno PhoneMaster: публичного API нет — статус неизвестен, не блокируем.
            0 -> CheckState.UNKNOWN
            // 2) Батарея без ограничений: PowerManager.isIgnoringBatteryOptimizations (API 23+).
            1 -> {
                try {
                    val pm = activity.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
                    if (pm.isIgnoringBatteryOptimizations(activity.packageName)) CheckState.CHECKED else CheckState.UNCHECKED
                } catch (_: Exception) {
                    CheckState.UNKNOWN
                }
            }
            // 3) Энергосбережение Tecno: ключи читаем best-effort; 0 = выключено/ок, 1 = включено/плохо.
            2 -> {
                try {
                    val cr = activity.contentResolver
                    val local = Settings.System.getInt(cr, "background_power_saving_enable", -1)
                    if (local == 0) return CheckState.CHECKED
                    if (local == 1) return CheckState.UNCHECKED
                    val global = Settings.Global.getInt(cr, "adaptive_battery_management_enabled", -1)
                    if (global == 0) return CheckState.CHECKED
                    if (global == 1) return CheckState.UNCHECKED
                    CheckState.UNKNOWN
                } catch (_: Exception) {
                    CheckState.UNKNOWN
                }
            }
            // 4) Приостановка в неактивный период: PackageManager.isAutoRevokeWhitelisted (API 31+).
            //    true = приложение в allowlist = авто-отзыв выключен = хорошо.
            3 -> {
                try {
                    if (android.os.Build.VERSION.SDK_INT < 31) return CheckState.UNKNOWN
                    if (activity.packageManager.isAutoRevokeWhitelisted(activity.packageName)) CheckState.CHECKED else CheckState.UNCHECKED
                } catch (_: Exception) {
                    CheckState.UNKNOWN
                }
            }
            else -> null
        }
    }

    fun bgWorkSheet(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed)
            return
        val states = (0..3).map { bgCheckState(activity, it) }
        val autostartSub = if (states[0] == CheckState.UNKNOWN) activity.getString(R.string.bg_prompt_autostart_sub_unknown) else activity.getString(R.string.bg_prompt_autostart_sub)
        val batterySub = when (states[1]) {
            CheckState.CHECKED -> activity.getString(R.string.bg_prompt_battery_sub_on)
            CheckState.UNCHECKED -> activity.getString(R.string.bg_prompt_battery_sub_off)
            else -> activity.getString(R.string.bg_prompt_battery_sub)
        }
        val powersaveSub = when (states[2]) {
            CheckState.CHECKED -> activity.getString(R.string.bg_prompt_powersave_sub_on)
            CheckState.UNCHECKED -> activity.getString(R.string.bg_prompt_powersave_sub_off)
            else -> activity.getString(R.string.bg_prompt_powersave_sub)
        }
        val autorevokeSub = when (states[3]) {
            CheckState.CHECKED -> activity.getString(R.string.bg_prompt_autorevoke_sub_on)
            CheckState.UNCHECKED -> activity.getString(R.string.bg_prompt_autorevoke_sub_off)
            else -> activity.getString(R.string.bg_prompt_autorevoke_sub_unknown)
        }
        sheet(
            activity,
            activity.getString(R.string.bg_prompt_title),
            listOf(
                Item(title = activity.getString(R.string.bg_prompt_autostart), subtitle = autostartSub, iconRes = R.drawable.ic_play_circle, accent = true, checkState = states[0]),
                Item(title = activity.getString(R.string.bg_prompt_battery), subtitle = batterySub, iconRes = R.drawable.ic_battery, checkState = states[1]),
                Item(title = activity.getString(R.string.bg_prompt_powersave), subtitle = powersaveSub, iconRes = R.drawable.ic_bolt, checkState = states[2]),
                Item(title = activity.getString(R.string.bg_prompt_autorevoke), subtitle = autorevokeSub, iconRes = R.drawable.ic_timer, checkState = states[3]),
                Item(title = activity.getString(R.string.bg_prompt_not_now), iconRes = R.drawable.ic_close),
            ),
            body = activity.getString(R.string.bg_prompt_body),
            onPick = { index ->
                when (index) {
                    0 -> startActivitySafe(activity, autostartIntent(activity))
                    1 -> startActivitySafe(activity, batteryIntent(activity))
                    2 -> startActivitySafe(activity, powersaveIntent(activity))
                    3 -> startActivitySafe(activity, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}")))
                }
            },
        )
    }

    /**
     * Выбор цвета в стиле Lucent: предпросмотр, ползунки R/G/B и две подписи-кнопки.
     * Пока двигают ползунки, зовём onPreview (живой предпросмотр в движке);
     * «Готово» отдаёт цвет в onPick, закрытие мимо окна — onDismiss.
     */
    fun colorPicker(
        activity: Activity,
        initialColor: Int,
        onPreview: (Int) -> Unit,
        onDismiss: () -> Unit,
        onPick: (Int) -> Unit,
    ) {
        if (activity.isFinishing || activity.isDestroyed)
            return
        dismissCurrent()

        var red = (initialColor shr 16) and 0xFF
        var green = (initialColor shr 8) and 0xFF
        var blue = initialColor and 0xFF
        var picked = false

        val dialog = Dialog(activity, ThemeHelper.sheetThemeRes(activity))
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(activity, 20).toFloat()
                setColor(activity.palette.sheet)
                setStroke(dp(activity, 1), activity.palette.line)
            }
            setPadding(dp(activity, 18), dp(activity, 12), dp(activity, 18), dp(activity, 8))
        }

        root.addView(TextView(activity).apply {
            text = activity.getString(R.string.color_picker_title)
            setTextColor(activity.palette.dim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            letterSpacing = 0.06f
            isAllCaps = true
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(0, dp(activity, 4), 0, dp(activity, 10))
        })

        val preview = View(activity).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(activity, 12).toFloat()
                setColor(argb(red, green, blue))
                setStroke(dp(activity, 1), activity.palette.line)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(activity, 54)
            )
        }
        root.addView(preview)

        val valueLabels = arrayOfNulls<TextView>(3)
        val bars = arrayOfNulls<android.widget.SeekBar>(3)
        val hexInput = EditText(activity).apply {
            hint = "#RRGGBB"
            setTextColor(activity.palette.text)
            setHintTextColor(activity.palette.dim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.MONOSPACE
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            filters = arrayOf(InputFilter.LengthFilter(7))
            setPadding(0, 0, 0, 0)
        }
        var syncing = false
        fun syncHexField() {
            if (hexInput.hasFocus())
                return
            syncing = true
            hexInput.setText(String.format("#%06X", argb(red, green, blue) and 0xFFFFFF))
            hexInput.setSelection(hexInput.text.length)
            syncing = false
        }
        hexInput.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                syncHexField()
                return@setOnFocusChangeListener
            }
            // При фокусе очищаем поле (видна подсказка #RRGGBB): ввод нового кода сразу его задаёт.
            syncing = true
            hexInput.setText("")
            syncing = false
            // Клавиатура не должна закрывать палитру: с открытым HEX-полем поднимаем окно наверх.
            dialog.window?.let { window ->
                window.setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
                window.setLayout(activity.resources.displayMetrics.widthPixels - dp(activity, 20), ViewGroup.LayoutParams.WRAP_CONTENT)
            }
        }
        fun updateColor(notify: Boolean) {
            val value = argb(red, green, blue)
            (preview.background as? GradientDrawable)?.setColor(value)
            preview.invalidate()
            valueLabels[0]?.text = red.toString()
            valueLabels[1]?.text = green.toString()
            valueLabels[2]?.text = blue.toString()
            syncHexField()
            if (notify)
                onPreview(value)
        }

        val setters = listOf<(Int) -> Unit>(
            { value -> red = value },
            { value -> green = value },
            { value -> blue = value },
        )
        val labels = listOf("R", "G", "B")
        labels.forEachIndexed { index, label ->
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(activity, 6), 0, dp(activity, 6))
            }
            row.addView(TextView(activity).apply {
                text = label
                setTextColor(activity.palette.dim)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(dp(activity, 18), ViewGroup.LayoutParams.WRAP_CONTENT)
            })
            val current = when (index) {
                0 -> red
                1 -> green
                else -> blue
            }
            val bar = android.widget.SeekBar(activity).apply {
                max = 255
                progress = current
                progressTintList = android.content.res.ColorStateList.valueOf(activity.palette.accent)
                thumbTintList = android.content.res.ColorStateList.valueOf(activity.palette.accent)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: android.widget.SeekBar, value: Int, fromUser: Boolean) {
                        setters[index](value)
                        updateColor(fromUser)
                    }

                    override fun onStartTrackingTouch(bar: android.widget.SeekBar) {}
                    override fun onStopTrackingTouch(bar: android.widget.SeekBar) {}
                })
            }
            row.addView(bar)
            bars[index] = bar
            val number = TextView(activity).apply {
                text = current.toString()
                setTextColor(activity.palette.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(dp(activity, 38), ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            valueLabels[index] = number
            row.addView(number)
            root.addView(row)
        }

        val hexRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(activity, 8), 0, dp(activity, 2))
        }
        hexRow.addView(TextView(activity).apply {
            text = "HEX"
            setTextColor(activity.palette.dim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(dp(activity, 44), ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        hexRow.addView(hexInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(hexRow)

        hexInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (syncing)
                    return
                val clean = (s?.toString() ?: "").uppercase().filter { it in '0'..'9' || it in 'A'..'F' }
                if (clean.length == 6) {
                    val value = clean.toInt(16)
                    red = (value shr 16) and 0xFF
                    green = (value shr 8) and 0xFF
                    blue = value and 0xFF
                    syncing = true
                    bars[0]?.progress = red
                    bars[1]?.progress = green
                    bars[2]?.progress = blue
                    // Показываем код в каноническом виде #RRGGBB и ставим курсор в конец.
                    hexInput.setText("#" + clean)
                    hexInput.setSelection(hexInput.text.length)
                    syncing = false
                    updateColor(false)
                }
            }
        })

        val buttons = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(activity, 10), 0, dp(activity, 4))
        }
        buttons.addView(TextView(activity).apply {
            text = activity.getString(R.string.action_cancel)
            setTextColor(activity.palette.dim)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10))
            setOnClickListener { dialog.dismiss() }
        })
        buttons.addView(TextView(activity).apply {
            text = activity.getString(R.string.color_picker_done)
            setTextColor(activity.palette.accent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10))
            setOnClickListener {
                picked = true
                dialog.dismiss()
                onPick(argb(red, green, blue))
            }
        })
        root.addView(buttons)

        dialog.setContentView(root)
        dialog.window?.let { window ->
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val metrics = activity.resources.displayMetrics
            window.setLayout(metrics.widthPixels - dp(activity, 20), ViewGroup.LayoutParams.WRAP_CONTENT)
            window.setGravity(Gravity.BOTTOM)
            window.setDimAmount(0.6f)
            // ?????????? ??? HEX-???? ?? ?????? ????????? ???????: ????????? ???? ??? ???.
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN or android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED)
            window.decorView.setPadding(dp(activity, 10), dp(activity, 10), dp(activity, 10), dp(activity, 10))
        }
        dialog.setOnDismissListener {
            if (currentDialog === dialog)
                currentDialog = null
            // Закрыли мимо окна: страница ждёт ответа, сообщаем об отмене.
            if (!picked) {
                android.os.Handler(android.os.Looper.getMainLooper()).post { onDismiss() }
            }
        }
        currentDialog = dialog
        dialog.show()
        updateColor(false)
    }

    private fun argb(red: Int, green: Int, blue: Int): Int {
        return (0xFF shl 24) or ((red and 0xFF) shl 16) or ((green and 0xFF) shl 8) or (blue and 0xFF)
    }

    private fun dp(activity: Activity, value: Int): Int =
        (value * activity.resources.displayMetrics.density).toInt()
}
