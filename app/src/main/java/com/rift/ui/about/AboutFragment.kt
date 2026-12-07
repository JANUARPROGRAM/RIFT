package com.rift.ui.about

import android.os.Bundle
import android.view.View
import androidx.core.view.ViewCompat
import androidx.fragment.app.Fragment
import com.rift.BuildConfig
import com.rift.R
import com.rift.databinding.FragmentAboutBinding

class AboutFragment : Fragment(R.layout.fragment_about) {

    private var _binding: FragmentAboutBinding? = null
    private val binding get() = checkNotNull(_binding)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentAboutBinding.bind(view)
        binding.textVersion.text = getString(R.string.about_version_format, BuildConfig.VERSION_NAME)
        for (heading in listOf(binding.textTitle, binding.textSecurityTitle, binding.textScopeTitle)) {
            ViewCompat.setAccessibilityHeading(heading, true)
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
