package app.olauncher.ui

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.olauncher.BuildConfig
import app.olauncher.MainActivity
import app.olauncher.R
import app.olauncher.data.Constants
import app.olauncher.databinding.FragmentWidgetPickerBinding
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.widget.OlWidgetHostView
import app.olauncher.widget.GridSpec
import app.olauncher.widget.WidgetSpans
import app.olauncher.widget.WidgetStore
import app.olauncher.widget.widgetContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Widget picker: a row of app chips on top, and the selected app's widgets below,
 * each shown full width at the height it will get on the page.
 */
class WidgetPickerFragment : BaseFragment() {

    private var _binding: FragmentWidgetPickerBinding? = null
    private val binding get() = _binding!!

    private var groups: List<AppGroup> = emptyList()
    private var selectedGroup = 0
    private lateinit var adapter: WidgetPreviewAdapter

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentWidgetPickerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val pageKey = arguments?.getString(Constants.Key.PAGE) ?: run {
            findNavController().popBackStack()
            return
        }
        val context = requireContext()
        val pageWidgets = WidgetStore(context).get(pageKey)
        val spec = WidgetSpans.spec(context)

        adapter = WidgetPreviewAdapter(
            spec = spec,
            // The cells it will get on this page: its designed size, or smaller if the page is full
            spans = { info ->
                WidgetSpans.place(context, info, -1, pageWidgets)?.let { it.colSpan to it.rowSpan }
                    ?: WidgetSpans.defaultSpans(context, info, spec)
            },
            onPick = { info -> (activity as? MainActivity)?.widgetAddFlow?.start(info, pageKey) },
        )
        binding.widgetPickerList.layoutManager = LinearLayoutManager(context)
        binding.widgetPickerList.adapter = adapter

        selectedGroup = savedInstanceState?.getInt(KEY_SELECTED) ?: 0
        val appContext = context.applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            groups = withContext(Dispatchers.IO) { loadGroups(appContext) }
            val b = _binding ?: return@launch
            b.widgetPickerEmpty.isVisible = groups.isEmpty()
            b.widgetPickerSubtitle.isVisible = groups.isNotEmpty()
            buildChips()
            selectGroup(selectedGroup.coerceIn(0, (groups.size - 1).coerceAtLeast(0)))
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_SELECTED, selectedGroup)
    }

    private fun loadGroups(context: Context): List<AppGroup> {
        val pm = context.packageManager
        val providers = try {
            AppWidgetManager.getInstance(context).installedProviders
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
        return providers
            .groupBy { it.provider.packageName }
            .map { (pkg, infos) ->
                val appName = try {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                } catch (e: Exception) {
                    pkg
                }
                val widgets = infos
                    .map { WidgetEntry(it.loadLabel(pm).orEmpty(), sizeLabel(context, it), specsLabel(context, it), it) }
                    .sortedBy { it.label.lowercase() }
                AppGroup(appName, widgets)
            }
            .sortedBy { it.appName.lowercase() }
    }

    private fun sizeLabel(context: Context, info: AppWidgetProviderInfo): String {
        val (w, h) = WidgetSpans.defaultSpans(context, info, WidgetSpans.spec(context))
        return "$w × $h"
    }

    /** What the widget's app declares, shown in the test build to compare sizes. */
    private fun specsLabel(context: Context, info: AppWidgetProviderInfo): String {
        val d = context.resources.displayMetrics.density
        fun dp(px: Int) = (px / d).toInt()
        val spec = WidgetSpans.spec(context)
        val limits = WidgetSpans.limits(context, info, spec)
        val parts = mutableListOf(
            "min ${dp(info.minWidth)}×${dp(info.minHeight)}dp",
            "resize-min ${dp(info.minResizeWidth)}×${dp(info.minResizeHeight)}dp",
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            parts += "target ${info.targetCellWidth}×${info.targetCellHeight}"
            parts += "resize-max ${dp(info.maxResizeWidth)}×${dp(info.maxResizeHeight)}dp"
        }
        val mode = info.resizeMode
        parts += "resize " + listOfNotNull(
            "H".takeIf { mode and AppWidgetProviderInfo.RESIZE_HORIZONTAL != 0 },
            "V".takeIf { mode and AppWidgetProviderInfo.RESIZE_VERTICAL != 0 },
        ).joinToString("").ifEmpty { "none" }
        parts += "cells ${limits.minCols}-${limits.maxCols} × ${limits.minRows}-${limits.maxRows}"
        parts += "grid ${spec.columns}×${spec.rows} of ${spec.cellWidthDp.toInt()}×${spec.cellHeightDp.toInt()}dp"
        return parts.joinToString(" · ")
    }

    private fun buildChips() {
        val context = requireContext()
        val row = binding.widgetPickerChips
        row.removeAllViews()
        groups.forEachIndexed { index, group ->
            row.addView(TextView(context).apply {
                text = group.appName
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(14.dpToPx(), 8.dpToPx(), 14.dpToPx(), 8.dpToPx())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = 8.dpToPx() }
                setOnClickListener { selectGroup(index) }
            })
        }
    }

    private fun selectGroup(index: Int) {
        if (groups.isEmpty()) return
        selectedGroup = index
        val context = requireContext()
        val primary = context.getColorFromAttr(R.attr.primaryColor)
        val inverse = context.getColorFromAttr(R.attr.primaryInverseColor)
        val outline = context.getColorFromAttr(R.attr.primaryColorTrans50)
        val row = binding.widgetPickerChips
        for (i in 0 until row.childCount) {
            val chip = row.getChildAt(i) as TextView
            val selected = i == index
            chip.background = GradientDrawable().apply {
                cornerRadius = 18.dpToPx().toFloat()
                if (selected) setColor(primary) else setStroke(1.dpToPx(), outline)
            }
            chip.setTextColor(if (selected) inverse else primary)
        }
        // Keep the selected chip in view
        row.getChildAt(index)?.let { chip ->
            binding.widgetPickerChipsScroll.post {
                _binding?.widgetPickerChipsScroll?.smoothScrollTo((chip.left - 20.dpToPx()).coerceAtLeast(0), 0)
            }
        }
        adapter.submit(groups[index].widgets)
        binding.widgetPickerList.scrollToPosition(0)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    data class AppGroup(val appName: String, val widgets: List<WidgetEntry>)
    data class WidgetEntry(val label: String, val size: String, val specs: String, val info: AppWidgetProviderInfo)

    private inner class WidgetPreviewAdapter(
        private val spec: GridSpec,
        private val spans: (AppWidgetProviderInfo) -> Pair<Int, Int>,
        private val onPick: (AppWidgetProviderInfo) -> Unit,
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        private var items: List<WidgetEntry> = emptyList()
        private val density = resources.displayMetrics.density
        private val images = HashMap<String, Drawable?>()

        fun submit(newItems: List<WidgetEntry>) {
            items = newItems
            @Suppress("NotifyDataSetChanged")
            notifyDataSetChanged()
        }

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.adapter_widget_picker_item, parent, false)
            view.findViewById<View>(R.id.widgetPreviewFrame).clipToOutline = true
            return object : RecyclerView.ViewHolder(view) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val entry = items[position]
            val item = holder.itemView
            item.findViewById<TextView>(R.id.widgetLabel).text = entry.label
            item.findViewById<TextView>(R.id.widgetSize).text = entry.size
            item.findViewById<TextView>(R.id.widgetSpecs).apply {
                isVisible = BuildConfig.DEBUG
                text = entry.specs
            }
            val add = item.findViewById<TextView>(R.id.widgetAdd)
            add.contentDescription = getString(R.string.add_named_widget, entry.label)
            add.setOnClickListener { onPick(entry.info) }

            val frame = item.findViewById<FrameLayout>(R.id.widgetPreviewFrame)
            // Exactly the size it is drawn at on the page
            val (cols, rows) = spans(entry.info)
            frame.layoutParams = (frame.layoutParams as LinearLayout.LayoutParams).apply {
                width = (spec.widthDp(cols) * density).toInt()
                height = (spec.heightDp(rows) * density).toInt()
                gravity = Gravity.CENTER_HORIZONTAL
            }
            frame.removeAllViews()
            frame.addView(buildPreview(frame.context, entry.info), matchParent())
            // Transparent layer on top: the preview isn't interactive, a tap on it adds the widget
            frame.addView(View(frame.context).apply {
                contentDescription = getString(R.string.add_named_widget, entry.label)
                setOnClickListener { onPick(entry.info) }
            }, matchParent())
        }

        private fun matchParent() = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        )

        /** The widget's own live preview when it has one, otherwise its preview picture or icon. */
        private fun buildPreview(context: Context, info: AppWidgetProviderInfo): View {
            livePreview(context, info)?.let { remoteViews ->
                try {
                    return OlWidgetHostView(context.widgetContext()).apply {
                        setAppWidget(NO_WIDGET_ID, info)
                        setPadding(0, 0, 0, 0)
                        updateAppWidget(remoteViews)
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
            return ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                val pad = 16.dpToPx()
                setPadding(pad, pad, pad, pad)
                loadImage(this, info)
            }
        }

        private fun livePreview(context: Context, info: AppWidgetProviderInfo): RemoteViews? {
            // Android 15+: previews the widget's app generated from its real content
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                try {
                    AppWidgetManager.getInstance(context).getWidgetPreview(
                        info.provider, info.profile, AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
                    )?.let { return it }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
            // Android 12+: a layout the app ships to show what the widget looks like
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && info.previewLayout != Resources.ID_NULL)
                return RemoteViews(info.provider.packageName, info.previewLayout)
            return null
        }

        private fun loadImage(image: ImageView, info: AppWidgetProviderInfo) {
            val key = info.provider.flattenToString()
            image.tag = key
            if (images.containsKey(key)) {
                image.setImageDrawable(images[key])
                return
            }
            val appContext = image.context.applicationContext
            viewLifecycleOwner.lifecycleScope.launch {
                val drawable = withContext(Dispatchers.IO) {
                    try {
                        info.loadPreviewImage(appContext, 0) ?: info.loadIcon(appContext, 0)
                    } catch (e: Exception) {
                        null
                    }
                }
                images[key] = drawable
                if (image.tag == key) image.setImageDrawable(drawable)
            }
        }
    }

    private companion object {
        const val KEY_SELECTED = "selected_group"
        const val NO_WIDGET_ID = -1
    }
}
