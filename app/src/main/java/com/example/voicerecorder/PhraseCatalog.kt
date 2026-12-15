package com.example.voicerecorder

enum class PhraseLevel(val title: String, val description: String) {
    LEVEL_1("Level 1 · Words", "အသုံးများသော စကားလုံးနှင့် အသံအုပ်စုများ"),
    LEVEL_2("Level 2 · Phrases", "စကားစုတိုနှင့် နေ့စဉ်သုံးစကား"),
    LEVEL_3("Level 3 · Sentences", "သဘာဝကျသော စာကြောင်းနှင့် pause များ")
}

object PhraseCatalog {
    val byLevel: Map<PhraseLevel, List<String>> = mapOf(
        // Level 1 is intentionally empty. The user will add verified words by import.
        PhraseLevel.LEVEL_1 to emptyList(),
        PhraseLevel.LEVEL_2 to emptyList(),
        PhraseLevel.LEVEL_3 to emptyList()
    )
}
