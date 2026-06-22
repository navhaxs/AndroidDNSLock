package com.twohandslifted.dnslock

import android.app.Dialog
import android.os.Bundle
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment

class PinEntryDialog : DialogFragment() {

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val view = layoutInflater.inflate(R.layout.dialog_pin_entry, null)
        val etPin = view.findViewById<EditText>(R.id.etPin)

        return AlertDialog.Builder(requireContext())
            .setTitle("Enter PIN")
            .setMessage("Enter your PIN to disable DNS Lock.")
            .setView(view)
            .setPositiveButton("Unlock", null)
            .setNegativeButton("Cancel", null) // cancel: dialog dismisses, switch stays locked
            .create()
            .also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val pin = etPin.text.toString()
                        if (LockRepository(requireContext()).verifyPin(pin)) {
                            parentFragmentManager.setFragmentResult(RESULT_KEY, Bundle())
                            dismiss()
                        } else {
                            etPin.text.clear()
                            Toast.makeText(context, "Incorrect PIN", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
    }

    companion object {
        const val TAG = "pin_entry"
        const val RESULT_KEY = "pin_entry_result"
    }
}
