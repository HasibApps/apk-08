package com.example.ui.profile

import android.app.KeyguardManager
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.example.R
import com.example.VeaxApplication
import com.example.databinding.FragmentProfileBinding
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class ProfileFragment : Fragment() {

    private var _binding: FragmentProfileBinding? = null
    private val binding get() = _binding!!

    private val prefsRepo
        get() = (requireActivity().application as VeaxApplication).userPreferencesRepository

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentProfileBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        ViewCompat.setOnApplyWindowInsetsListener(binding.profileRoot) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }

        binding.btnProfileBack.setOnClickListener { parentFragmentManager.popBackStack() }

        viewLifecycleOwner.lifecycleScope.launch {
            val prefs = prefsRepo.preferencesFlow.first()
            binding.etProfileName.setText(prefs.profileName)
            binding.switchProfileAppLock.isChecked = prefs.appLockEnabled
            updateAvatar(prefs.profileName)
            updateLockWarning(prefs.appLockEnabled)

            // Attach listeners after initial values are set so they don't fire on load.
            binding.switchProfileAppLock.setOnCheckedChangeListener { _, checked ->
                updateLockWarning(checked)
                viewLifecycleOwner.lifecycleScope.launch {
                    prefsRepo.update { it.copy(appLockEnabled = checked) }
                }
            }
        }

        binding.btnSaveProfile.setOnClickListener {
            val name = binding.etProfileName.text?.toString()?.trim().orEmpty()
            viewLifecycleOwner.lifecycleScope.launch {
                prefsRepo.update { it.copy(profileName = name) }
                updateAvatar(name)
                Toast.makeText(requireContext(), R.string.profile_saved, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun updateAvatar(name: String) {
        binding.tvAvatar.text = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "V"
    }

    private fun updateLockWarning(lockOn: Boolean) {
        val km = requireContext().getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val secure = km?.isDeviceSecure == true
        binding.tvLockWarning.visibility = if (lockOn && !secure) View.VISIBLE else View.GONE
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
