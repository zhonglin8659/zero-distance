package com.zerodistance.admin.ui

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.zerodistance.admin.data.AdminSessionStore
import com.zerodistance.admin.databinding.ActivityAdminFundBinding

class AdminFundActivity : AppCompatActivity() {
    private lateinit var binding: ActivityAdminFundBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AdminSessionStore.isLoggedIn) {
            finish()
            return
        }
        binding = ActivityAdminFundBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.toolbar.setNavigationOnClickListener { finish() }

        binding.rowPayment.setOnClickListener {
            startActivity(Intent(this, AdminPaymentQrActivity::class.java))
        }
        binding.rowUserTx.setOnClickListener {
            startActivity(AdminTransactionsActivity.intent(this, "user"))
        }
        binding.rowLedger.setOnClickListener {
            startActivity(AdminTransactionsActivity.intent(this, "ledger"))
        }
    }
}