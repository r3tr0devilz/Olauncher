package app.olauncher.ui

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.olauncher.MainActivity
import app.olauncher.R
import app.olauncher.data.Constants
import app.olauncher.databinding.FragmentWidgetPickerBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lists every widget installed on the phone, grouped by app. Tapping one adds it to the page. */
class WidgetPickerFragment : BaseFragment() {

    private var _binding: FragmentWidgetPickerBinding? = null
    private val binding get() = _binding!!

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
        val adapter = WidgetPickerAdapter { info ->
            (activity as? MainActivity)?.widgetAddFlow?.start(info, pageKey)
        }
        binding.widgetPickerList.layoutManager = LinearLayoutManager(requireContext())
        binding.widgetPickerList.adapter = adapter

        val appContext = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val rows = withContext(Dispatchers.IO) { loadRows(appContext) }
            val b = _binding ?: return@launch
            b.widgetPickerEmpty.isVisible = rows.isEmpty()
            adapter.submit(rows)
        }
    }

    private fun loadRows(context: Context): List<Row> {
        val pm = context.packageManager
        val providers = try {
            AppWidgetManager.getInstance(context).installedProviders
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
        return providers
            .map { info ->
                val pkg = info.provider.packageName
                val appName = try {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                } catch (e: Exception) {
                    pkg
                }
                Triple(appName, info.loadLabel(pm).orEmpty(), info)
            }
            .groupBy { it.first }
            .toSortedMap(String.CASE_INSENSITIVE_ORDER)
            .flatMap { (appName, widgets) ->
                listOf(Row.Header(appName)) +
                        widgets.sortedBy { it.second.lowercase() }.map { Row.Widget(it.second, it.third) }
            }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    sealed class Row {
        data class Header(val appName: String) : Row()
        data class Widget(val label: String, val info: AppWidgetProviderInfo) : Row()
    }

    private inner class WidgetPickerAdapter(
        private val onPick: (AppWidgetProviderInfo) -> Unit,
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        private var rows: List<Row> = emptyList()
        private val previews = HashMap<String, Drawable?>()

        fun submit(newRows: List<Row>) {
            rows = newRows
            @Suppress("NotifyDataSetChanged")
            notifyDataSetChanged()
        }

        override fun getItemCount() = rows.size

        override fun getItemViewType(position: Int) = if (rows[position] is Row.Header) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            val layout = if (viewType == 0) R.layout.adapter_widget_picker_header else R.layout.adapter_widget_picker_item
            return object : RecyclerView.ViewHolder(inflater.inflate(layout, parent, false)) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val row = rows[position]) {
                is Row.Header -> (holder.itemView as TextView).text = row.appName
                is Row.Widget -> {
                    holder.itemView.findViewById<TextView>(R.id.widgetLabel).text = row.label
                    holder.itemView.setOnClickListener { onPick(row.info) }
                    bindPreview(holder.itemView.findViewById(R.id.widgetPreview), row.info)
                }
            }
        }

        private fun bindPreview(image: ImageView, info: AppWidgetProviderInfo) {
            val key = info.provider.flattenToString()
            image.tag = key
            if (previews.containsKey(key)) {
                image.setImageDrawable(previews[key])
                image.isVisible = previews[key] != null
                return
            }
            image.setImageDrawable(null)
            image.isVisible = false
            val context = image.context.applicationContext
            viewLifecycleOwner.lifecycleScope.launch {
                val drawable = withContext(Dispatchers.IO) {
                    try {
                        info.loadPreviewImage(context, 0) ?: info.loadIcon(context, 0)
                    } catch (e: Exception) {
                        null
                    }
                }
                previews[key] = drawable
                if (image.tag == key) {
                    image.setImageDrawable(drawable)
                    image.isVisible = drawable != null
                }
            }
        }
    }
}
