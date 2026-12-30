package app.phonedive

import android.app.AlertDialog
import android.graphics.Typeface
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Provider model, backup provider, and voice language picker dialogs extracted from [MainActivity]
 * to keep the activity focused on lifecycle and high-level layout orchestration.
 */
internal fun MainActivity.addOpenRouterModelPickers() {
    val models = prefs.openrouterModels
    val mainId = prefs.openrouterModel
    val matchedPreset = OpenRouterPreset.matching(mainId)
    val presetHeader = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    presetHeader.addView(rowLabel(getString(R.string.openrouter_preset_label)), LinearLayout.LayoutParams(0, -2, 1f))
    if (matchedPreset == null) {
        presetHeader.addView(TextView(this).apply {
            text = getString(R.string.openrouter_preset_custom)
            textSize = 11.5f
            setTextColor(accentBlue)
        })
    }
    providerConfig.addView(presetHeader, lp(top = 4, bottom = 6))
    val presetBar = segmentedContainer()
    listOf(
        OpenRouterPreset.FASTEST to R.string.openrouter_preset_fastest,
        OpenRouterPreset.BALANCED to R.string.openrouter_preset_balanced,
        OpenRouterPreset.CAREFUL to R.string.openrouter_preset_careful,
    ).forEach { (preset, labelRes) ->
        presetBar.addView(segmentBtn(getString(labelRes), matchedPreset == preset) {
            prefs.openrouterModel = preset.modelId
            if (prefs.openrouterBackupModel.isBlank()) prefs.openrouterBackupModel = preset.backupModelId
            AgentService.instance?.applySettings()
            refresh()
        })
    }
    providerConfig.addView(presetBar, lp(bottom = 10))
    if (OpenRouterStats.requests > 0) {
        val avg = OpenRouterStats.avgStepSeconds?.let { String.format(Locale.US, "%.1fs", it) } ?: "–"
        providerConfig.addView(mutedText(getString(R.string.openrouter_session_tally, OpenRouterStats.requests, avg, OpenRouterStats.totalUsd)), lp(bottom = 4))
    }
    OpenRouterStats.remainingCreditUsd?.let { credit ->
        providerConfig.addView(TextView(this).apply {
            text = getString(R.string.openrouter_credit_remaining, credit)
            textSize = 11.5f
            setTextColor(accentGreen)
        }, lp(bottom = 8))
    }
    if (!prefs.openrouterKey.isNullOrBlank() && OpenRouterStats.remainingCreditUsd == null) {
        val k = prefs.openrouterKey!!
        scope.launch {
            OpenRouterPlanner(k, mainId).warm("")
            if (OpenRouterStats.remainingCreditUsd != null && prefs.provider == "openrouter") renderProviders()
        }
    }

    val mainInfo = models.firstOrNull { it.id == mainId }
    val mainDisplay = buildString {
        append(mainInfo?.name ?: mainId)
        val price = mainInfo?.pricingLabel
        if (!price.isNullOrBlank()) append("  ·  ").append(price)
    }

    providerConfig.addView(rowLabel(getString(R.string.label_main_model)), lp(top = 4, bottom = 6))
    providerConfig.addView(pickerField(mainDisplay) {
        showOpenRouterModelPicker(isBackup = false)
    }, lp(bottom = 8))

    val backupId = prefs.openrouterBackupModel
    val backupInfo = models.firstOrNull { it.id == backupId }
    val backupDisplay = if (backupId.isBlank()) {
        getString(R.string.option_none)
    } else {
        buildString {
            append(backupInfo?.name ?: backupId)
            val price = backupInfo?.pricingLabel
            if (!price.isNullOrBlank()) append("  ·  ").append(price)
        }
    }
    providerConfig.addView(rowLabel(getString(R.string.label_backup_model)), lp(bottom = 6))
    providerConfig.addView(pickerField(backupDisplay) {
        showOpenRouterModelPicker(isBackup = true)
    }, lp(bottom = 6))

    providerConfig.addView(TextView(this).apply {
        text = getString(R.string.btn_refresh_list)
        textSize = 13f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(accentBlueDeep)
        setPadding(0, dp(6f), 0, dp(6f))
        setOnClickListener {
            text = getString(R.string.btn_refreshing)
            isEnabled = false
            scope.launch {
                runCatching { OpenRouterCatalog.fetchModels(prefs.openrouterKey) }
                    .onSuccess { fetched ->
                        prefs.openrouterModelsJson = OpenRouterModelInfo.listToJson(fetched)
                        Toast.makeText(this@addOpenRouterModelPickers, getString(R.string.toast_models_count, fetched.size), Toast.LENGTH_SHORT).show()
                    }
                    .onFailure { Toast.makeText(this@addOpenRouterModelPickers, it.message, Toast.LENGTH_LONG).show() }
                renderProviders()
            }
        }
    }, lp(bottom = 4))
}

/** Searchable dark OpenRouter model picker with Vision filter, pricing tags, and Custom ID option. */
internal fun MainActivity.showOpenRouterModelPicker(isBackup: Boolean) {
    val allModels = prefs.openrouterModels
    val selectedId = if (isBackup) prefs.openrouterBackupModel else prefs.openrouterModel
    var visionOnly = true
    var query = ""

    val container = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16f), dp(12f), dp(16f), dp(8f))
        setBackgroundColor(bgPage)
    }
    val searchField = cleanInput(getString(R.string.hint_search_models), "")
    container.addView(searchField, lp(bottom = 8))

    val filterBar = segmentedContainer()
    val listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val scroll = ScrollView(this).apply {
        layoutParams = LinearLayout.LayoutParams(-1, dp(340f))
        addView(listContainer)
    }

    lateinit var dialog: AlertDialog

    fun renderFilterAndList() {
        filterBar.removeAllViews()
        filterBar.addView(segmentBtn(getString(R.string.filter_vision_only), visionOnly) {
            visionOnly = true
            renderFilterAndList()
        })
        filterBar.addView(segmentBtn(getString(R.string.filter_all_models), !visionOnly) {
            visionOnly = false
            renderFilterAndList()
        })

        listContainer.removeAllViews()
        if (isBackup && query.isBlank()) {
            val noneActive = selectedId.isBlank()
            listContainer.addView(openRouterRow(
                title = getString(R.string.option_none),
                subtitle = "",
                badge = "",
                active = noneActive
            ) {
                prefs.openrouterBackupModel = ""
                AgentService.instance?.applySettings()
                dialog.dismiss()
                renderProviders()
            }, lp(bottom = 4))
        }

        val q = query.trim().lowercase(Locale.US)
        val filtered = allModels.filter { m ->
            (!visionOnly || m.supportsVision) &&
                (q.isEmpty() || m.id.lowercase(Locale.US).contains(q) || m.name.lowercase(Locale.US).contains(q))
        }.take(80)

        if (filtered.isEmpty()) {
            listContainer.addView(mutedText(getString(R.string.empty_model_search)), lp(top = 12, bottom = 12))
        } else {
            for (m in filtered) {
                val active = m.id == selectedId
                val badge = buildString {
                    if (m.supportsVision) append(getString(R.string.badge_vision))
                    if (m.pricingLabel.isNotBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append(m.pricingLabel)
                    }
                }
                listContainer.addView(openRouterRow(m.name, m.id, badge, active) {
                    if (isBackup) prefs.openrouterBackupModel = m.id else prefs.openrouterModel = m.id
                    AgentService.instance?.applySettings()
                    dialog.dismiss()
                    refresh()
                }, lp(bottom = 4))
            }
        }
    }

    container.addView(filterBar, lp(bottom = 10))
    container.addView(scroll, lp(bottom = 8))

    val customBtn = TextView(this).apply {
        text = getString(R.string.option_other_model)
        textSize = 13.5f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(accentBlueDeep)
        gravity = Gravity.CENTER
        setPadding(dp(8f), dp(10f), dp(8f), dp(6f))
        setOnClickListener {
            dialog.dismiss()
            askCustomOpenRouterModel(isBackup)
        }
    }
    container.addView(customBtn)

    searchField.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            query = s?.toString().orEmpty()
            renderFilterAndList()
        }
        override fun afterTextChanged(s: Editable?) {}
    })

    dialog = AlertDialog.Builder(this, dialogTheme)
        .setTitle(getString(if (isBackup) R.string.label_backup_model else R.string.dialog_openrouter_model_title))
        .setView(container)
        .setNegativeButton(getString(R.string.btn_cancel), null)
        .create()
    renderFilterAndList()
    dialog.show()
}

private fun MainActivity.openRouterRow(title: String, subtitle: String, badge: String, active: Boolean, onClick: () -> Unit) =
    LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
        background = rounded(
            bgField,
            GraphitePalette.CORNER_RADIUS_DP,
            if (active) accentBlue else strokeSubtle
        )
        setOnClickListener { onClick() }
        val topRow = LinearLayout(this@openRouterRow).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topRow.addView(TextView(this@openRouterRow).apply {
            text = (if (active) "✓ " else "") + title
            textSize = 13.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(if (active) accentBlueDeep else textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6f) }
        })
        if (badge.isNotBlank()) {
            topRow.addView(TextView(this@openRouterRow).apply {
                text = badge
                textSize = 11f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(if (active) accentBlueDeep else accentGreen)
            })
        }
        addView(topRow)
        if (subtitle.isNotBlank()) {
            addView(TextView(this@openRouterRow).apply {
                text = subtitle
                textSize = 11.5f
                setTextColor(textMuted)
                setPadding(0, dp(2f), 0, 0)
            })
        }
    }

internal fun MainActivity.askCustomOpenRouterModel(isBackup: Boolean) {
    val current = if (isBackup) prefs.openrouterBackupModel else prefs.openrouterModel
    val field = cleanInput("provider/model-id", current)
    AlertDialog.Builder(this, dialogTheme)
        .setTitle(getString(R.string.dialog_other_model_title))
        .setView(field)
        .setPositiveButton(getString(R.string.btn_use)) { _, _ ->
            val id = field.text.toString().trim()
            if (id.isNotEmpty() || isBackup) {
                if (isBackup) prefs.openrouterBackupModel = id else prefs.openrouterModel = id
                AgentService.instance?.applySettings()
                refresh()
            }
        }
        .setNegativeButton(getString(R.string.btn_cancel), null)
        .show()
}

internal fun MainActivity.backupOptions() = listOf(
    "auto" to getString(R.string.backup_auto),
    "off" to getString(R.string.backup_off),
    "openrouter" to "OpenRouter",
    "gemini_flash" to "Gemini Flash",
    "deepseek" to "DeepSeek",
    "chatgpt" to "ChatGPT",
    "claude" to "Claude",
)

internal fun MainActivity.addBackupProviderPicker() {
    val options = backupOptions()
    val currentLabel = options.firstOrNull { it.first == prefs.backupProvider }?.second ?: prefs.backupProvider
    providerConfig.addView(divider(), lp(top = 8, bottom = 10))
    providerConfig.addView(rowLabel(getString(R.string.label_backup_provider)), lp(bottom = 6))
    providerConfig.addView(pickerField(currentLabel) {
        val labels = options.map { it.second }.toTypedArray()
        val idx = options.indexOfFirst { it.first == prefs.backupProvider }
        AlertDialog.Builder(this, dialogTheme)
            .setTitle(getString(R.string.dialog_backup_provider_title))
            .setSingleChoiceItems(labels, idx) { d, which ->
                d.dismiss()
                prefs.backupProvider = options[which].first
                AgentService.instance?.applySettings()
                refresh()
            }
            .setNegativeButton(getString(R.string.btn_cancel), null)
            .show()
    }, lp(bottom = 4))
    providerConfig.addView(mutedText(getString(R.string.hint_backup_provider)), lp(bottom = 4))
}

internal fun MainActivity.addChatGptModelPickers() {
    val models = prefs.chatGptModels
    val model = prefs.chatGptModel
    val info = models.firstOrNull { it.id == model }
    val efforts = info?.efforts?.ifEmpty { null } ?: ChatGptModelInfo.STANDARD_EFFORTS
    val effort = prefs.chatGptEffectiveEffort(model)

    providerConfig.addView(rowLabel(getString(R.string.label_model)), lp(top = 4, bottom = 6))
    providerConfig.addView(pickerField(info?.name ?: model) {
        val names = models.map { it.name } + getString(R.string.option_other_model)
        AlertDialog.Builder(this, dialogTheme)
            .setTitle(getString(R.string.dialog_chatgpt_model_title))
            .setSingleChoiceItems(names.toTypedArray(), models.indexOfFirst { it.id == model }) { d, which ->
                d.dismiss()
                if (which < models.size) {
                    prefs.chatGptModel = models[which].id
                    AgentService.instance?.applySettings()
                    refresh()
                } else askCustomChatGptModel()
            }
            .setNegativeButton(getString(R.string.btn_cancel), null)
            .show()
    }, lp(bottom = 4))
    val hint = when {
        models.isEmpty() && prefs.chatGptSignedIn -> getString(R.string.hint_no_model_list_refresh)
        models.isEmpty() -> getString(R.string.hint_signin_model_list)
        info == null -> getString(R.string.hint_model_not_in_list)
        else -> info.description
    }
    if (hint.isNotBlank()) providerConfig.addView(mutedText(hint), lp(bottom = 10))

    providerConfig.addView(rowLabel(getString(R.string.label_reasoning)), lp(bottom = 6))
    providerConfig.addView(pickerField(effortLabel(effort)) {
        AlertDialog.Builder(this, dialogTheme)
            .setTitle(getString(R.string.dialog_reasoning_title))
            .setSingleChoiceItems(efforts.map { effortLabel(it) }.toTypedArray(), efforts.indexOf(effort)) { d, which ->
                d.dismiss()
                prefs.setChatGptEffort(model, efforts[which])
                AgentService.instance?.applySettings()
                renderProviders()
            }
            .setNegativeButton(getString(R.string.btn_cancel), null)
            .show()
    }, lp(bottom = 4))
    providerConfig.addView(mutedText(getString(R.string.hint_reasoning_slower)), lp(bottom = 8))

    if (prefs.chatGptSignedIn) {
        providerConfig.addView(TextView(this).apply {
            text = getString(R.string.btn_refresh_list); textSize = 13f; setTypeface(typeface, Typeface.BOLD)
            setTextColor(accentBlueDeep); setPadding(0, dp(6f), 0, dp(6f))
            setOnClickListener {
                text = getString(R.string.btn_refreshing); isEnabled = false
                scope.launch {
                    runCatching { chatGptAuth.refreshModels() }
                        .onSuccess { Toast.makeText(this@addChatGptModelPickers, getString(R.string.toast_models_count, it.size), Toast.LENGTH_SHORT).show() }
                        .onFailure { Toast.makeText(this@addChatGptModelPickers, it.message, Toast.LENGTH_LONG).show() }
                    renderProviders()
                }
            }
        }, lp(bottom = 4))
    }
}

internal fun MainActivity.askCustomVoiceLanguage() {
    val initial = if (prefs.languageMode == VoiceLanguages.AUTO_CODE) "" else prefs.languageMode
    val field = cleanInput(getString(R.string.hint_custom_language_code), initial)
    AlertDialog.Builder(this, dialogTheme)
        .setTitle(getString(R.string.dialog_other_language_title))
        .setView(field)
        .setPositiveButton(getString(R.string.btn_use)) { _, _ ->
            val raw = field.text.toString().trim()
            if (raw.isNotEmpty()) {
                prefs.languageMode = VoiceLanguages.normalize(raw)
                AgentService.instance?.applySettings()
                refresh()
            }
        }
        .setNegativeButton(getString(R.string.btn_cancel), null)
        .show()
}

internal fun MainActivity.askCustomChatGptModel() {
    val field = cleanInput(getString(R.string.hint_custom_model_id), prefs.chatGptModel)
    AlertDialog.Builder(this, dialogTheme)
        .setTitle(getString(R.string.dialog_other_model_title))
        .setView(field)
        .setPositiveButton(getString(R.string.btn_use)) { _, _ ->
            val id = field.text.toString().trim()
            if (id.isNotEmpty()) {
                prefs.chatGptModel = id
                AgentService.instance?.applySettings()
                refresh()
            }
        }
        .setNegativeButton(getString(R.string.btn_cancel), null)
        .show()
}

internal fun MainActivity.effortLabel(e: String) = when (e.lowercase(Locale.US)) {
    "xhigh" -> getString(R.string.effort_xhigh)
    "high" -> getString(R.string.effort_high)
    "medium" -> getString(R.string.effort_medium)
    "low" -> getString(R.string.effort_low)
    "minimal" -> getString(R.string.effort_minimal)
    "none" -> getString(R.string.effort_none)
    else -> e.replaceFirstChar { it.uppercase() }
}
