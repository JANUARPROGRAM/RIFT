package com.rift.ui.editor

import android.os.Bundle
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.google.android.material.snackbar.Snackbar
import com.rift.R
import com.rift.databinding.FragmentConnectionEditorBinding
import com.rift.storage.HostError
import com.rift.storage.NameError
import com.rift.storage.PortError
import com.rift.ui.appContainer
import com.rift.ui.launchOnStarted

class ConnectionEditorFragment : Fragment(R.layout.fragment_connection_editor) {

    private var _binding: FragmentConnectionEditorBinding? = null
    private val binding get() = checkNotNull(_binding)

    private val viewModel: ConnectionEditorViewModel by viewModels {
        ConnectionEditorViewModel.factory(appContainer, arguments?.getString(ARG_PROFILE_ID))
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentConnectionEditorBinding.bind(view)
        ViewCompat.setAccessibilityHeading(binding.textTitle, true)
        binding.buttonSave.setOnClickListener { submit() }
        binding.inputPassword.setOnEditorActionListener { _, _, _ ->
            submit()
            true
        }

        launchOnStarted { viewModel.uiState.collect(::render) }
        launchOnStarted { viewModel.events.collect(::handle) }
    }

    private fun submit() {
        hideKeyboard()
        viewModel.save(
            name = binding.inputName.text?.toString().orEmpty(),
            host = binding.inputHost.text?.toString().orEmpty(),
            portText = binding.inputPort.text?.toString().orEmpty(),
            password = binding.inputPassword.text?.toString().orEmpty(),
            clearPassword = binding.checkClearPassword.isVisible && binding.checkClearPassword.isChecked,
        )
    }

    private fun render(state: EditorUiState) {
        binding.progress.isVisible = state.isLoading
        binding.textLoadError.isVisible = state.loadFailed
        binding.form.isVisible = !state.isLoading && !state.loadFailed

        binding.textTitle.setText(if (state.isEditing) R.string.editor_title_edit else R.string.editor_title_new)

        // Nilai awal diterapkan sekali; setelah rotasi, teks dipulihkan oleh view itu sendiri.
        state.initial?.let { initial ->
            binding.inputName.setText(initial.name)
            binding.inputHost.setText(initial.host)
            binding.inputPort.setText(initial.port)
            viewModel.onInitialApplied()
        }

        binding.checkClearPassword.isVisible = state.hasStoredPassword
        binding.layoutPassword.helperText = getString(
            if (state.hasStoredPassword) R.string.editor_password_keep_hint else R.string.editor_password_helper,
        )

        binding.layoutName.error = state.errors.name?.let { getString(nameMessage(it)) }
        binding.layoutHost.error = state.errors.host?.let { getString(hostMessage(it)) }
        binding.layoutPort.error = state.errors.port?.let { getString(portMessage(it)) }
        binding.buttonSave.isEnabled = !state.isSaving
    }

    private fun handle(event: EditorEvent) {
        when (event) {
            EditorEvent.Saved -> findNavController().navigateUp()
            is EditorEvent.SaveFailed ->
                Snackbar.make(binding.root, R.string.editor_save_failed, Snackbar.LENGTH_LONG).show()
        }
    }

    private fun nameMessage(error: NameError) = when (error) {
        NameError.EMPTY -> R.string.error_name_empty
        NameError.TOO_LONG -> R.string.error_name_too_long
    }

    private fun hostMessage(error: HostError) = when (error) {
        HostError.EMPTY -> R.string.error_host_empty
        HostError.INVALID -> R.string.error_host_invalid
    }

    private fun portMessage(error: PortError) = when (error) {
        PortError.EMPTY -> R.string.error_port_empty
        PortError.NOT_A_NUMBER -> R.string.error_port_not_number
        PortError.OUT_OF_RANGE -> R.string.error_port_range
    }

    private fun hideKeyboard() {
        WindowCompat.getInsetsController(requireActivity().window, binding.root)
            .hide(WindowInsetsCompat.Type.ime())
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    private companion object {
        const val ARG_PROFILE_ID = "profileId"
    }
}
