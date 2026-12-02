package app.kilo.ui.root

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilo.data.FoodRepository
import app.kilo.data.ProfileRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class RootState { Loading, NeedsOnboarding, Ready }

class RootViewModel(profiles: ProfileRepository, foods: FoodRepository) : ViewModel() {
    init {
        // The food library has to be in place before AI results are matched against it, which can
        // happen from the chat without ever opening the food pages.
        viewModelScope.launch { runCatching { foods.ensureSeeded() } }
    }

    val state: StateFlow<RootState> = combine(profiles.profile, profiles.goal) { profile, goal ->
        if (profile == null || goal == null) RootState.NeedsOnboarding else RootState.Ready
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RootState.Loading)
}
