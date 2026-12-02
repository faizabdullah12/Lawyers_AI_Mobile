package com.faiz.lawyersai

import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import com.faiz.lawyersai.databinding.FragmentPlaceholderBinding

/** Halaman sementara untuk menu yang belum dikerjakan. */
class PlaceholderFragment : Fragment(R.layout.fragment_placeholder) {

    companion object {
        fun newInstance(title: String, stage: String) = PlaceholderFragment().apply {
            arguments = bundleOf("title" to title, "stage" to stage)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = FragmentPlaceholderBinding.bind(view)
        val title = arguments?.getString("title").orEmpty()
        val stage = arguments?.getString("stage").orEmpty()

        b.tvTitle.text = title
        b.tvMsg.text = "Halaman $title\nakan dikerjakan di $stage."
        b.btnMenu.setOnClickListener { (requireActivity() as MainActivity).openDrawer() }
    }
}