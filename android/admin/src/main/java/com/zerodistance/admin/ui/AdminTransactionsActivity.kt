package com.zerodistance.admin.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.zerodistance.admin.data.AdminRepository
import com.zerodistance.admin.data.AdminSessionStore
import com.zerodistance.admin.databinding.ActivityAdminTransactionsBinding
import com.zerodistance.admin.ui.adapters.AdminTransactionAdapter
import com.zerodistance.core.util.formatYuan
import com.zerodistance.core.util.showToast
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class AdminTransactionsActivity : AppCompatActivity() {
    private lateinit var binding: ActivityAdminTransactionsBinding
    private lateinit var adapter: AdminTransactionAdapter
    private var mode = "user"
    private var searchJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AdminSessionStore.isLoggedIn) {
            finish()
            return
        }
        mode = intent.getStringExtra(EXTRA_MODE) ?: "user"
        binding = ActivityAdminTransactionsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.title = if (mode == "ledger") "平台交易流水" else "用户交易款项"
        binding.summaryCard.visibility = if (mode == "ledger") View.VISIBLE else View.GONE

        adapter = AdminTransactionAdapter()
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter

        binding.searchEdit.doAfterTextChanged {
            searchJob?.cancel()
            searchJob = lifecycleScope.launch {
                delay(300)
                load()
            }
        }
        load()
    }

    override fun onResume() {
        super.onResume()
        if (AdminSessionStore.isLoggedIn && ::binding.isInitialized) load()
    }

    private fun load() {
        val header = AdminSessionStore.adminHeader() ?: run { finish(); return }
        val query = binding.searchEdit.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        lifecycleScope.launch {
            try {
                val list = AdminRepository.api.adminTransactions(header, query = query)
                adapter.submit(list)
                binding.emptyText.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
                if (mode == "ledger") {
                    val summary = AdminRepository.api.transactionSummary(header)
                    binding.summaryTotal.text = "¥${formatYuan(summary.paidTotalCents)}"
                    binding.summaryPaidCount.text = summary.paidCount.toString()
                    binding.summaryPending.text =
                        (summary.pendingCount + summary.acceptedCount).toString()
                }
            } catch (e: Exception) {
                handleError(e)
            }
        }
    }

    private fun handleError(e: Exception) {
        if (AdminRepository.isSessionInvalid(e)) {
            AdminRepository.logout()
            showToast(this, "管理员登录已失效")
            finish()
        } else {
            showToast(this, AdminRepository.readableError(e))
        }
    }

    companion object {
        private const val EXTRA_MODE = "mode"

        fun intent(context: Context, mode: String): Intent {
            return Intent(context, AdminTransactionsActivity::class.java)
                .putExtra(EXTRA_MODE, mode)
        }
    }
}