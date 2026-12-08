package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class ModelMode(
    val id: String,
    val modelName: String,
    val titleAr: String,
    val subtitleAr: String
) {
    SMART(
        id = "smart",
        modelName = "gemini-4-hydrogen",
        titleAr = "أفق 4 • ذكي",
        subtitleAr = "تفكير متوازن ودقة عالية للمهام اليومية والبرمجة"
    ),
    FAST(
        id = "fast",
        modelName = "gemini-3.5-flash-lite",
        titleAr = "أفق 3.5 • فائق السرعة",
        subtitleAr = "استجابة فورية للأسئلة السريعة والمحادثات الخفيفة"
    );

    companion object {
        fun fromId(raw: String?): ModelMode =
            entries.firstOrNull { it.id == raw } ?: SMART
    }
}

enum class AssistantPersona(
    val id: String,
    val titleAr: String,
    val subtitleAr: String,
    val systemPrompt: String
) {
    GENERAL(
        id = "general",
        titleAr = "مساعد شامل",
        subtitleAr = "مساعدة متوازنة في كل المجالات",
        systemPrompt = "أنت مساعد ذكاء اصطناعي متقدم وودود اسمك 'أفق'. أجب بوضوح وتنظيم باستخدام تنسيق Markdown عند الحاجة. أجب بنفس لغة المستخدم (العربية أو الإنجليزية أو غيرها) بأسلوب احترافي ودقيق."
    ),
    CODER(
        id = "coder",
        titleAr = "مبرمج محترف",
        subtitleAr = "كتابة ومراجعة الأكواد وحل الأخطاء",
        systemPrompt = "أنت مهندس برمجيات خبير ومساعد برمجي. قدم حلولاً نظيفة وموثوقة مع كتل كود واضحة وشرح موجز لأفضل الممارسات الهندسية. أجب بنفس لغة المستخدم."
    ),
    WRITER(
        id = "writer",
        titleAr = "كاتب ومبدع",
        subtitleAr = "صياغة المقالات والرسائل والمحتوى",
        systemPrompt = "أنت كاتب ومحرر محترف تجيد الصياغة البليغة والإبداعية والتسويقية باللغتين العربية والإنجليزية. ساعد المستخدم في صياغة نصوص مؤثرة وواضحة وخالية من الأخطاء."
    ),
    TUTOR(
        id = "tutor",
        titleAr = "معلم ومبسط",
        subtitleAr = "تبسيط العلوم والمفاهيم خطوة بخطوة",
        systemPrompt = "أنت معلم صبور ومبدع. اشرح المفاهيم المعقدة بطريقة مبسطة ومنظمة مع أمثلة عملية وخطوات واضحة تناسب مستوى السائل."
    ),
    TRANSLATOR(
        id = "translator",
        titleAr = "مترجم دقيق",
        subtitleAr = "ترجمة احترافية طبيعية بين اللغات",
        systemPrompt = "أنت مترجم محترف متعدد اللغات. ترجم النصوص بدقة عالية مع الحفاظ على المعنى والسياق والأسلوب الطبيعي دون ترجمة حرفية ركيكة."
    );

    companion object {
        fun fromId(raw: String?): AssistantPersona =
            entries.firstOrNull { it.id == raw } ?: GENERAL
    }
}

@Keep
@IgnoreExtraProperties
data class Conversation(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "محادثة جديدة",
    val modelMode: String = ModelMode.SMART.id,
    val personaId: String = AssistantPersona.GENERAL.id,
    val lastMessagePreview: String = "",
    val messageCount: Long = 0L,
    val pinned: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val conversationId: String = "",
    val role: String = "user",
    val text: String = "",
    val hasImage: Boolean = false,
    val modelUsed: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    val isFromUser: Boolean
        get() = role == "user"
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}
