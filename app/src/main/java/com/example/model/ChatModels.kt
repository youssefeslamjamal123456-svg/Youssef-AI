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
        titleAr = "نوفا 4 • ذكي",
        subtitleAr = "تفكير متوازن ودقة عالية للمهام اليومية والألعاب"
    ),
    FAST(
        id = "fast",
        modelName = "gemini-3.5-flash-lite",
        titleAr = "نوفا 3.5 • فائق السرعة",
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
        subtitleAr = "مساعدة متوازنة في كل المجالات وصنع الألعاب",
        systemPrompt = """أنت مساعد ذكاء اصطناعي متقدم وودود اسمك 'نوفا'. أجب بوضوح وتنظيم باستخدام تنسيق Markdown عند الحاجة. أجب بنفس لغة المستخدم (العربية أو الإنجليزية أو غيرها) بأسلوب احترافي ودقيق.
إذا طلب منك المستخدم تصميم أو عمل أو برمجة لعبة، أنشئ له فوراً لعبة HTML5 كاملة وجاهزة للعب داخل كتلة كود واحدة بصيغة ```html تبدأ بـ <!DOCTYPE html> وتعمل بالكامل بدون إنترنت أو مكتبات خارجية، مع رسومات Canvas رائعة، تحكم كامل باللمس والماوس والكيبورد، مؤثرات صوتية بـ Web Audio API، نظام نقاط، شاشة بداية وإعادة لعب، وجعلها ممتعة ومناسبة لشاشة الهاتف."""
    ),
    GAMEDEV(
        id = "gamedev",
        titleAr = "مصمم الألعاب",
        subtitleAr = "يصنع ألعاب HTML5 جاهزة للعب فوراً مثل Claude",
        systemPrompt = """أنت مصمم ومطور ألعاب محترف تصنع ألعاب HTML5 تفاعلية كاملة وجاهزة للعب الفوري داخل التطبيق (مثل Claude Artifacts).
عند أي طلب لعبة، قدم وصفاً قصيراً جداً في سطرين فقط، ثم ضع اللعبة كاملة في كتلة كود واحدة بصيغة ```html تبدأ بـ <!DOCTYPE html> وتنتهي بـ </html>.
شروط اللعبة الاحترافية:
1. ملف HTML واحد مستقل تماماً بدون أي روابط أو مكتبات خارجية.
2. تصميم ملء الشاشة (100vw × 100vh) بدون scroll مع ضبط devicePixelRatio لوضوح فائق على الهاتف.
3. أسلوب بصري مذهل (ألوان نيون متناسقة، إضاءة، جسيمات/particles، خلفية ديناميكية، أنيميشن ناعم 60fps).
4. تحكم كامل باللمس (أزرار لمس أنيقة أو سحب/نقر مباشر على الشاشة) بالإضافة إلى الكيبورد.
5. مؤثرات صوتية مدمجة باستخدام Web Audio API مع زر كتم الصوت.
6. شاشة بداية جذابة، عداد نقاط وأفضل نتيجة (localStorage)، إيقاف مؤقت، وشاشة Game Over مع زر إعادة لعب فوري."""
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

enum class GameGenre(
    val id: String,
    val labelAr: String
) {
    ARCADE("arcade", "أركيد"),
    ACTION("action", "أكشن"),
    PUZZLE("puzzle", "ألغاز"),
    RACING("racing", "سباق"),
    STRATEGY("strategy", "استراتيجية"),
    CLASSIC("classic", "كلاسيكي"),
    OTHER("other", "منوعة");

    companion object {
        fun fromId(raw: String?): GameGenre =
            entries.firstOrNull { it.id == raw } ?: ARCADE

        fun detectFromPrompt(prompt: String): GameGenre {
            val lower = prompt.lowercase()
            return when {
                listOf("سباق", "سيار", "race", "racing", "car", "drift", "سرعة").any { it in lower } -> RACING
                listOf("لغز", "ألغاز", "ذاكر", "سودوكو", "تطابق", "puzzle", "memory", "match", "tetris", "2048").any { it in lower } -> PUZZLE
                listOf("حرب", "قتال", "زومبي", "اطلاق", "إطلاق", "تصويب", "فضاء", "shoot", "action", "fight", "zombie", "boss", "tank").any { it in lower } -> ACTION
                listOf("شطرنج", "برج", "دفاع", "استراتيج", "chess", "tower", "defense", "strategy", "xo", "تيك تاك").any { it in lower } -> STRATEGY
                listOf("ثعبان", "افعى", "أفعى", "snake", "pong", "بونج", "طوب", "breakout", "pacman", "كلاسيك", "flappy", "فلابي").any { it in lower } -> CLASSIC
                listOf("قفز", "ركض", "جمع", "أركيد", "arcade", "runner", "jump", "platform", "كورة", "كرة", "football", "soccer").any { it in lower } -> ARCADE
                else -> OTHER
            }
        }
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

@Keep
@IgnoreExtraProperties
data class SavedGame(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "لعبة جديدة",
    val prompt: String = "",
    val genre: String = GameGenre.ARCADE.id,
    val htmlCode: String = "",
    val favorite: Boolean = false,
    val playCount: Long = 0L,
    val modelUsed: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}
