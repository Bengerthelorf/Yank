package homes.snaix.app.yank.ui.detail

import androidx.lifecycle.ViewModel
import homes.snaix.app.yank.data.repo.HistoryRepository

class RecordDetailViewModel(repo: HistoryRepository, id: String) : ViewModel() {
    val record = repo.observe(id)
}
