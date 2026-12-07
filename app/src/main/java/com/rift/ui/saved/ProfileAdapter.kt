package com.rift.ui.saved

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.rift.R
import com.rift.databinding.ItemProfileBinding
import com.rift.storage.ConnectionProfile

class ProfileAdapter(
    private val onOpen: (ConnectionProfile) -> Unit,
    private val onDelete: (ConnectionProfile) -> Unit,
) : ListAdapter<ConnectionProfile, ProfileAdapter.ViewHolder>(Diff) {

    class ViewHolder(val binding: ItemProfileBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
        ViewHolder(ItemProfileBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val profile = getItem(position)
        val b = holder.binding
        b.textName.text = profile.name
        b.textEndpoint.text = formatEndpoint(profile)
        b.iconLock.isVisible = profile.hasPassword
        b.buttonDelete.contentDescription =
            b.root.context.getString(R.string.profile_delete_cd, profile.name)
        b.root.setOnClickListener { onOpen(profile) }
        b.buttonDelete.setOnClickListener { onDelete(profile) }
    }

    private fun formatEndpoint(profile: ConnectionProfile): String =
        // Alamat IPv6 diberi tanda kurung agar port tidak ambigu.
        if (profile.host.contains(':')) "[${profile.host}]:${profile.port}" else "${profile.host}:${profile.port}"

    private object Diff : DiffUtil.ItemCallback<ConnectionProfile>() {
        override fun areItemsTheSame(a: ConnectionProfile, b: ConnectionProfile) = a.id == b.id
        override fun areContentsTheSame(a: ConnectionProfile, b: ConnectionProfile) = a == b
    }
}
