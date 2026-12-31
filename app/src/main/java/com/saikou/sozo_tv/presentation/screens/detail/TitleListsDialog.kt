package com.saikou.sozo_tv.presentation.screens.detail

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isInvisible
import androidx.fragment.app.DialogFragment
import com.saikou.sozo_tv.data.remote.lists.UserListKind
import com.saikou.sozo_tv.databinding.DialogTitleListsBinding
import com.saikou.sozo_tv.databinding.ItemTitleListBinding
import com.saikou.sozo_tv.presentation.screens.bookmark.label
import com.saikou.sozo_tv.presentation.screens.play.dialog.applyGlassWindow
import com.saikou.sozo_tv.presentation.viewmodel.DetailViewModel
import com.saikou.sozo_tv.utils.TV_FOCUS_SCALE_ROW
import com.saikou.sozo_tv.utils.applyTvFocusScale
import org.koin.androidx.viewmodel.ext.android.activityViewModel

/** Watching, watch later, watched or dropped: a title has one of them, or none. */
class TitleListsDialog : DialogFragment() {
    private val model: DetailViewModel by activityViewModel()

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog =
        super.onCreateDialog(savedInstanceState).apply { applyGlassWindow() }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        val binding = DialogTitleListsBinding.inflate(inflater, container, false)
        val status = model.standing.value?.status
        val rows = UserListKind.STATUSES.associateWith { kind ->
            ItemTitleListBinding.inflate(inflater, binding.listRows, true).apply {
                listName.setText(kind.label)
                listCheck.isInvisible = kind != status
                root.isSelected = kind == status
                root.applyTvFocusScale(TV_FOCUS_SCALE_ROW)
                root.setOnClickListener {
                    model.toggle(kind)
                    dismiss()
                }
            }
        }
        val first = rows.getValue(status ?: UserListKind.STATUSES.first()).root
        first.post { first.requestFocus() }
        return binding.root
    }
}
