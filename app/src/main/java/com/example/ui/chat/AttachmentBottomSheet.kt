package com.example.ui.chat

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.databinding.BottomSheetAttachmentBinding
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import java.io.File
import java.util.UUID

class AttachmentBottomSheet(
    private val supportsImages: Boolean,
    private val onUriSelected: (Uri) -> Unit
) : BottomSheetDialogFragment() {

    private var _binding: BottomSheetAttachmentBinding? = null
    private val binding get() = _binding!!
    private var pendingCameraUri: Uri? = null

    private val photoPickerLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onUriSelected(uri)
            dismiss()
        }
    }

    private val openDocLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onUriSelected(uri)
            dismiss()
        }
    }

    private val takePictureLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            onUriSelected(uri)
            dismiss()
        }
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchCamera()
        else Toast.makeText(requireContext(), "Camera permission is required to take a photo.", Toast.LENGTH_SHORT).show()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetAttachmentBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.tvAttachmentModelHint.text = if (supportsImages) {
            "Images, PDF, DOCX, and TXT/code files supported (max 15 MB)"
        } else {
            "Current model supports PDF, DOCX, and TXT/code (switch to a Vision model for images)"
        }

        binding.optionUploadImage.setOnClickListener {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }

        binding.optionTakePhoto.setOnClickListener {
            if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED
            ) {
                launchCamera()
            } else {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }

        binding.optionUploadPdf.setOnClickListener {
            openDocLauncher.launch(arrayOf("application/pdf"))
        }

        binding.optionUploadDocument.setOnClickListener {
            openDocLauncher.launch(
                arrayOf(
                    "application/pdf",
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    "text/plain",
                    "text/markdown",
                    "text/csv",
                    "application/json",
                    "*/*"
                )
            )
        }
    }

    private fun launchCamera() {
        val dir = File(requireContext().cacheDir, "camera").apply { mkdirs() }
        val photoFile = File(dir, "capture_${UUID.randomUUID()}.jpg")
        val uri = FileProvider.getUriForFile(
            requireContext(),
            "${requireContext().packageName}.fileprovider",
            photoFile
        )
        pendingCameraUri = uri
        takePictureLauncher.launch(uri)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
