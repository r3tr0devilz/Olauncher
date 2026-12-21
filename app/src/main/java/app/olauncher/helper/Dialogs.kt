package app.olauncher.helper

import android.content.Context
import android.graphics.Rect
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.TextView
import androidx.annotation.MenuRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.ListPopupWindow
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.TextViewCompat
import androidx.core.view.isVisible
import app.olauncher.data.Prefs
import app.olauncher.databinding.DialogBaseBinding

/**
 * Shows a popup menu hanging off the end edge of this view.
 * [configure] can add or tweak items before the menu is shown.
 *
 * The launcher's window reaches under the navigation bar (FLAG_LAYOUT_NO_LIMITS), so
 * PopupMenu thinks it has room down there and long menus run off the bottom. A menu
 * that fits below is the system PopupMenu as always; a longer one is a ListPopupWindow
 * sized to the room actually left, opening upward or scrolling.
 */
fun View.showPopupMenu(
    @MenuRes menuRes: Int = 0,
    configure: (Menu) -> Unit = {},
    gravity: Int = Gravity.END,
    onItemClick: (MenuItem) -> Unit,
) {
    val popup = PopupMenu(context, this, gravity)
    if (menuRes != 0) popup.menuInflater.inflate(menuRes, popup.menu)
    configure(popup.menu)
    popup.setOnMenuItemClickListener { item ->
        onItemClick(item)
        true
    }
    // The system popup menu when it fits below this view, as it always was
    if (fitsBelow(popup.menu)) return popup.show()
    try {
        showFittedPopupMenu(menuRes, configure, gravity, onItemClick)
    } catch (e: Exception) {
        // Never let a menu take the launcher down
        e.printStackTrace()
        popup.show()
    }
}

/** Whether a menu with these items fits between this view and the navigation bar. */
private fun View.fitsBelow(menu: Menu): Boolean = try {
    val dp = resources.displayMetrics.density
    val value = TypedValue()
    val itemHeight = if (context.theme.resolveAttribute(androidx.appcompat.R.attr.dropdownListPreferredItemHeight, value, true))
        TypedValue.complexToDimensionPixelSize(value.data, resources.displayMetrics) else (48 * dp).toInt()
    val count = (0 until menu.size()).count { menu.getItem(it).isVisible }
    val bottomBar = ViewCompat.getRootWindowInsets(this)
        ?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.tappableElement())?.bottom ?: 0
    val location = IntArray(2)
    getLocationInWindow(location)
    val below = rootView.height - bottomBar - (24 * dp).toInt() - (location[1] + height)
    count * itemHeight + (16 * dp).toInt() <= below
} catch (e: Exception) {
    true
}

private fun View.showFittedPopupMenu(
    @MenuRes menuRes: Int,
    configure: (Menu) -> Unit,
    gravity: Int,
    onItemClick: (MenuItem) -> Unit,
): ListPopupWindow {
    // A PopupMenu only to build the items (it is never shown)
    val builder = PopupMenu(context, this)
    if (menuRes != 0) builder.menuInflater.inflate(menuRes, builder.menu)
    configure(builder.menu)
    val menu = builder.menu
    val items = (0 until menu.size()).map { menu.getItem(it) }.filter { it.isVisible }

    val metrics = resources.displayMetrics
    val dp = metrics.density
    val value = TypedValue()
    val textAppearance = if (context.theme.resolveAttribute(androidx.appcompat.R.attr.textAppearanceLargePopupMenu, value, true))
        value.resourceId else 0
    val itemHeight = if (context.theme.resolveAttribute(androidx.appcompat.R.attr.dropdownListPreferredItemHeight, value, true))
        TypedValue.complexToDimensionPixelSize(value.data, metrics) else (48 * dp).toInt()
    val padH = (16 * dp).toInt()

    fun itemView(): TextView = TextView(context).apply {
        if (textAppearance != 0) TextViewCompat.setTextAppearance(this, textAppearance)
        minHeight = itemHeight
        this.gravity = Gravity.CENTER_VERTICAL or Gravity.START
        setPadding(padH, 0, padH, 0)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    val popup = ListPopupWindow(context, null, androidx.appcompat.R.attr.popupMenuStyle)
    popup.setAdapter(object : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View =
            ((convertView as? TextView) ?: itemView()).apply { text = items[position].title }
    })
    popup.anchorView = this
    popup.isModal = true
    popup.setDropDownGravity(gravity)

    // As wide as the widest item, in steps of 56dp like PopupMenu, within the screen
    val measure = itemView()
    val widest = items.maxOfOrNull { item ->
        measure.text = item.title
        measure.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
        measure.measuredWidth
    } ?: 0
    val step = 56 * dp
    val width = (Math.ceil(widest / step.toDouble()) * step).toInt().coerceAtLeast((3 * step).toInt())
    popup.setContentWidth(width.coerceAtMost(rootView.width - (32 * dp).toInt()))

    // Room above and below this view, leaving out the status and navigation bars
    val bars = ViewCompat.getRootWindowInsets(this)
        ?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.tappableElement() or WindowInsetsCompat.Type.displayCutout())
    val margin = (24 * dp).toInt()
    val location = IntArray(2)
    getLocationInWindow(location)
    val below = rootView.height - (bars?.bottom ?: 0) - margin - (location[1] + height)
    val above = location[1] - (bars?.top ?: 0) - margin
    val padding = Rect().also { popup.background?.getPadding(it) }
    val needed = items.size * itemHeight + padding.top + padding.bottom
    when {
        needed <= below -> Unit // drops down as usual
        above > below -> {
            val h = needed.coerceAtMost(above)
            popup.height = h
            popup.verticalOffset = -(height + h)
        }
        else -> popup.height = below.coerceAtLeast(itemHeight)
    }

    popup.setOnItemClickListener { _, _, position, _ ->
        popup.dismiss()
        onItemClick(items[position])
    }
    popup.show()
    return popup
}

/**
 * App dialog: shows without bringing back a hidden status bar, and blurs the
 * screen behind it on Android 12+, fading blur and dialog out together on dismiss.
 */
class OlDialog(context: Context) : AlertDialog(context) {

    private var blur: WindowBlur? = null

    fun showRespectingStatusBar() {
        val window = window
        if (window == null || Prefs(context).showStatusBar) {
            show()
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            show()
            window.hideStatusBar()
            window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        }
        blur = window?.let { WindowBlur(it).apply { fadeIn() } }
    }

    override fun dismiss() {
        val blur = blur ?: return super.dismiss()
        this.blur = null
        blur.fadeOut { super.dismiss() }
    }
}

/**
 * Builds a dialog using the app's own layout: a title row with a close icon,
 * an optional [message] or custom [content], and a text [action] at the end.
 * [content] receives the container so the inflated view keeps its XML margins.
 */
fun Context.createDialog(
    @StringRes title: Int,
    @StringRes action: Int,
    @StringRes message: Int = 0,
    @StringRes neutral: Int = 0,
    onNeutral: () -> Unit = {},
    onAction: () -> Unit = {},
    content: ((ViewGroup) -> View)? = null,
): OlDialog {
    val dialog = OlDialog(this)
    val binding = DialogBaseBinding.inflate(LayoutInflater.from(dialog.context))
    binding.tvTitle.setText(title)
    binding.tvAction.setText(action)
    if (message != 0) {
        binding.tvMessage.setText(message)
        binding.tvMessage.isVisible = true
    }
    if (neutral != 0) {
        binding.tvNeutral.setText(neutral)
        binding.tvNeutral.isVisible = true
    }
    content?.let {
        binding.contentContainer.addView(it(binding.contentContainer))
        binding.contentContainer.isVisible = true
    }
    dialog.setView(binding.root)
    binding.ivClose.setOnClickListener { dialog.dismiss() }
    binding.tvNeutral.setOnClickListener {
        onNeutral()
        dialog.dismiss()
    }
    binding.tvAction.setOnClickListener {
        onAction()
        dialog.dismiss()
    }
    return dialog
}

/** Title with a close icon, a message and a single action. */
fun Context.showMessageDialog(
    @StringRes title: Int,
    @StringRes message: Int,
    @StringRes action: Int,
    onAction: () -> Unit,
): OlDialog {
    val dialog = createDialog(title, action, message = message, onAction = onAction)
    dialog.showRespectingStatusBar()
    return dialog
}
