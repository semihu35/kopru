package com.semihuzunoglu.kopru

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout

/**
 * Saved instruction profiles. Opened from Settings to manage them, or from a chat to pick one.
 * There are none at first; without a profile no instructions are sent to the model.
 */
class ProfilesActivity : BaseActivity() {
    companion object {
        private const val EXTRA_PICK = "pick"
        private const val EXTRA_CURRENT = "current"
        private const val RESULT = "profile"

        fun pickIntent(c: Context, current: String): Intent =
            Intent(c, ProfilesActivity::class.java).putExtra(EXTRA_PICK, true).putExtra(EXTRA_CURRENT, current)

        /** Null when nothing was picked; "" when "no instructions" was picked. */
        fun result(data: Intent?): String? = data?.getStringExtra(RESULT)
    }

    private lateinit var body: LinearLayout
    private val picking get() = intent.getBooleanExtra(EXTRA_PICK, false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        screenTitle(if (picking) R.string.instruction_profile else R.string.instruction_profiles)
        body = scrollPage().second
        // onResume draws the list, also when coming back from editing.
    }

    private fun render() {
        body.removeAllViews()
        pageHeading(body, if (picking) R.string.instruction_profile else R.string.instruction_profiles)
        body.addView(Ui.text(this, str(R.string.profiles_intro)))
        val current = if (picking) intent.getStringExtra(EXTRA_CURRENT) ?: "" else Prefs.defaultProfile
        val list = Prefs.profiles
        if (picking) {
            body.addView(Ui.button(this, mark(str(R.string.no_profile), current.isEmpty())) { pick("") })
            list.forEach { p -> body.addView(Ui.button(this, mark(p.name, p.id == current)) { pick(p.id) }) }
            body.addView(Ui.spacer(this))
            body.addView(Ui.button(this, str(R.string.manage_profiles)) { startActivity(Intent(this, ProfilesActivity::class.java)) })
            return
        }
        if (list.isEmpty()) body.addView(Ui.text(this, str(R.string.no_profiles)))
        list.forEach { p ->
            body.addView(Ui.heading(this, if (p.id == current) str(R.string.profile_default_mark, p.name) else p.name, 3))
            body.addView(Ui.text(this, p.text.take(300), 14f, auto = true))
            val row = Ui.row(this)
            row.addView(Ui.smallButton(this, str(R.string.edit)) { edit(p) })
            row.addView(Ui.smallButton(this, str(if (p.id == current) R.string.unset_default else R.string.set_default)) {
                Prefs.defaultProfile = if (p.id == current) "" else p.id
                render()
                Ui.announce(body, str(if (Prefs.defaultProfile.isEmpty()) R.string.default_profile_cleared else R.string.default_profile_set, p.name))
            })
            row.addView(Ui.smallButton(this, str(R.string.delete)) {
                Ui.confirm(this, str(R.string.delete_profile_q, p.name), null, str(R.string.delete)) {
                    Prefs.profiles = Prefs.profiles.filter { it.id != p.id }
                    if (Prefs.defaultProfile == p.id) Prefs.defaultProfile = ""
                    render()
                    Ui.announce(body, str(R.string.profile_deleted, p.name))
                }
            })
            body.addView(row)
        }
        body.addView(Ui.spacer(this))
        body.addView(Ui.button(this, str(R.string.add_profile)) { edit(null) })
    }

    override fun onResume() {
        super.onResume()
        if (::body.isInitialized) render()
    }

    private fun mark(name: String, selected: Boolean) = if (selected) str(R.string.selected_mark, name) else name

    private fun pick(id: String) {
        setResult(Activity.RESULT_OK, Intent().putExtra(RESULT, id))
        finish()
    }

    private fun edit(p: Profile?) {
        val name = Ui.input(this, str(R.string.profile_name_hint), false).apply { setText(p?.name ?: "") }
        val text = Ui.input(this, str(R.string.instructions_hint), true).apply {
            setText(p?.text ?: "")
            minLines = 4
            maxLines = 10
        }
        val wrap = Ui.vertical(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(Ui.labelFor(this@ProfilesActivity, str(R.string.profile_name), name))
            addView(name)
            addView(Ui.labelFor(this@ProfilesActivity, str(R.string.profile_text), text))
            addView(text)
        }
        val scroll = android.widget.ScrollView(this).apply { addView(wrap) }
        Ui.dialog(this).setTitle(l(if (p == null) R.string.add_profile else R.string.edit_profile)).setView(scroll)
            .setPositiveButton(l(R.string.save)) { _, _ ->
                val n = name.text.toString().trim()
                val t = text.text.toString().trim()
                if (n.isEmpty() || t.isEmpty()) {
                    Ui.announce(body, str(R.string.profile_incomplete))
                    return@setPositiveButton
                }
                Prefs.profiles = if (p == null) Prefs.profiles + Profile(name = n, text = t)
                else Prefs.profiles.map { if (it.id == p.id) it.copy(name = n, text = t) else it }
                render()
                Ui.announce(body, str(R.string.profile_saved, n))
            }
            .setNegativeButton(l(R.string.cancel), null).show()
    }
}
