package com.lagradost.cloudstream3.ui.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.lagradost.cloudstream3.R
import com.rajk2007.kino.ui.profile.ProfileScreen

class KinoProfileFragment : Fragment() {
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = ComposeView(requireContext()).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            ProfileScreen(
                onOpenProviders = {
                    // V64: the provider on/off list — the Extensions
                    // screen CloudStream ships, where every installed
                    // provider (the CNC studios, KDesa, Eclipsia) can be
                    // enabled/disabled. A disabled provider is unloaded,
                    // so it drops out of searches AND out of the
                    // companion merge automatically.
                    findNavController().navigate(R.id.action_navigation_global_to_navigation_settings_extensions)
                }
            )
        }
    }
}
