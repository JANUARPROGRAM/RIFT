package com.rift.ui

import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.rift.core.AppContainer
import com.rift.core.RiftApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Wadah dependensi aplikasi, diakses dari fragment yang sudah terpasang. */
val Fragment.appContainer: AppContainer
    get() = (requireActivity().application as RiftApplication).container

/** Menjalankan [block] hanya selama view fragment berada pada status STARTED. */
fun Fragment.launchOnStarted(block: suspend CoroutineScope.() -> Unit) {
    viewLifecycleOwner.lifecycleScope.launch {
        viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED, block)
    }
}
