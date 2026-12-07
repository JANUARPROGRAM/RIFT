package com.rift.ui.dashboard

import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.rift.R
import com.rift.databinding.FragmentDashboardBinding
import com.rift.ui.appContainer
import com.rift.ui.launchOnStarted

class DashboardFragment : Fragment(R.layout.fragment_dashboard) {

    private var _binding: FragmentDashboardBinding? = null
    private val binding get() = checkNotNull(_binding)

    private val viewModel: DashboardViewModel by viewModels { DashboardViewModel.factory(appContainer) }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentDashboardBinding.bind(view)
        ViewCompat.setAccessibilityHeading(binding.textTitle, true)
        ViewCompat.setAccessibilityHeading(binding.textStatusTitle, true)

        binding.buttonNew.setOnClickListener {
            findNavController().navigate(R.id.connectionEditorFragment, bundleOf("profileId" to null))
        }
        binding.buttonSaved.setOnClickListener {
            findNavController().navigate(R.id.savedConnectionsFragment)
        }

        launchOnStarted { viewModel.uiState.collect(::render) }
    }

    private fun render(state: DashboardUiState) {
        binding.textCount.text = when (state) {
            DashboardUiState.Loading -> getString(R.string.dashboard_loading)
            DashboardUiState.Error -> getString(R.string.dashboard_error)
            is DashboardUiState.Ready ->
                if (state.profileCount == 0) {
                    getString(R.string.dashboard_count_zero)
                } else {
                    getString(R.string.dashboard_count_format, state.profileCount)
                }
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
