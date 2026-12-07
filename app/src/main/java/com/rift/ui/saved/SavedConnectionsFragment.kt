package com.rift.ui.saved

import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.rift.R
import com.rift.databinding.FragmentSavedConnectionsBinding
import com.rift.storage.ConnectionProfile
import com.rift.ui.appContainer
import com.rift.ui.launchOnStarted

class SavedConnectionsFragment : Fragment(R.layout.fragment_saved_connections) {

    private var _binding: FragmentSavedConnectionsBinding? = null
    private val binding get() = checkNotNull(_binding)

    private val viewModel: SavedConnectionsViewModel by viewModels {
        SavedConnectionsViewModel.factory(appContainer)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentSavedConnectionsBinding.bind(view)
        ViewCompat.setAccessibilityHeading(binding.textTitle, true)

        val adapter = ProfileAdapter(onOpen = ::openEditor, onDelete = ::confirmDelete)
        binding.listProfiles.adapter = adapter
        binding.fabAdd.setOnClickListener { openEditor(null) }

        launchOnStarted { viewModel.uiState.collect { render(it, adapter) } }
        launchOnStarted {
            viewModel.events.collect { event ->
                when (event) {
                    SavedEvent.DeleteFailed ->
                        Snackbar.make(binding.root, R.string.delete_failed, Snackbar.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun render(state: SavedUiState, adapter: ProfileAdapter) {
        val message = when (state) {
            SavedUiState.Empty -> getString(R.string.saved_empty)
            SavedUiState.Error -> getString(R.string.saved_error)
            else -> null
        }
        binding.textMessage.text = message
        binding.textMessage.isVisible = message != null
        binding.listProfiles.isVisible = state is SavedUiState.Success
        adapter.submitList((state as? SavedUiState.Success)?.profiles.orEmpty())
    }

    private fun openEditor(profile: ConnectionProfile?) {
        findNavController().navigate(
            R.id.connectionEditorFragment,
            bundleOf("profileId" to profile?.id),
        )
    }

    private fun confirmDelete(profile: ConnectionProfile) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.delete_title)
            .setMessage(getString(R.string.delete_message, profile.name))
            .setPositiveButton(R.string.delete_confirm) { _, _ -> viewModel.delete(profile.id) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    override fun onDestroyView() {
        binding.listProfiles.adapter = null
        _binding = null
        super.onDestroyView()
    }
}
