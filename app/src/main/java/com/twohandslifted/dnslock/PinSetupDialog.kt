package com.twohandslifted.dnslock

import android.app.Dialog
import android.os.Bundle
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment

class PinSetupDialog : DialogFragment() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isCancelable = false // user must set a PIN or cancel (which exits the app)
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val view = layoutInflater.inflate(R.layout.dialog_pin_setup, null)
        val etPin = view.findViewById<EditText>(R.id.etPin)
        val etConfirm = view.findViewById<EditText>(R.id.etPinConfirm)

        return AlertDialog.Builder(requireContext())
            .setTitle("Create PIN")
            .setMessage("Set a PIN to protect your DNS lock. You will need it to disable the lock.")
            .setView(view)
            .setPositiveButton("Set PIN", null) // overridden below to prevent auto-dismiss
            .setNegativeButton("Cancel") { _, _ -> requireActivity().finish() }
            .create()
            .also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val pin = etPin.text.toString()
                        val confirm = etConfirm.text.toString()
                        when {
                            pin.length < 4 ->
                                Toast.makeText(context, "PIN must be at least 4 digits", Toast.LENGTH_SHORT).show()
                            pin != confirm ->
                                Toast.makeText(context, "PINs do not match", Toast.LENGTH_SHORT).show()
                            else -> {
                                LockRepository(requireContext()).setPin(pin)
                                parentFragmentManager.setFragmentResult(RESULT_KEY, Bundle())
                                dismiss()
                            }
                        }
                    }
                }
            }
    }

    companion object {
        const val TAG = "pin_setup"
        const val RESULT_KEY = "pin_setup_result"
    }
}
