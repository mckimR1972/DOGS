package com.teamdogs.dogs.tips

import java.time.LocalDate

/**
 * Short dog health tips shown on the home screen, one per day.
 * Every tip must be a widely accepted guideline from the named source. Review with the team before
 * adding food/medication tips. season == null means all year.
 */
enum class Season { SPRING, SUMMER, AUTUMN, WINTER;
    companion object {
        fun of(date: LocalDate) = when (date.monthValue) {
            3, 4, 5 -> SPRING; 6, 7, 8 -> SUMMER; 9, 10, 11 -> AUTUMN; else -> WINTER
        }
    }
}

data class HealthTip(val text: String, val source: String, val season: Season? = null)

const val HealthTipNotice = "일반적인 정보예요. 이상 증상이 있으면 수의사와 상담해 주세요."

private const val ASPCA = "ASPCA 동물 독성 센터"
private const val AVMA = "미국수의사회(AVMA)"
private const val AKC = "미국켄넬클럽(AKC)"
private const val AAHA = "미국동물병원협회(AAHA)"
private const val WSAVA = "세계소동물수의사회(WSAVA)"
private const val FDA = "미국 식품의약국(FDA)"
private const val MAFRA = "농림축산식품부"

val HealthTips: List<HealthTip> = listOf(
    // Food and poisons
    HealthTip("초콜릿은 강아지에게 독이에요. 다크 초콜릿일수록 더 위험해요.", ASPCA),
    HealthTip("포도와 건포도는 적은 양도 신장을 손상시킬 수 있어요.", ASPCA),
    HealthTip("양파·마늘·파·부추는 익혀도 적혈구를 손상시킬 수 있어요.", ASPCA),
    HealthTip("자일리톨이 든 껌·사탕은 아주 적은 양도 위험해요.", FDA),
    HealthTip("마카다미아는 강아지에게 구토·떨림·무기력을 일으킬 수 있어요.", ASPCA),
    HealthTip("커피·에너지음료 속 카페인은 강아지에게 위험해요.", ASPCA),
    HealthTip("술은 소량이어도 강아지에게 위험해요. 손 닿지 않게 두세요.", ASPCA),
    HealthTip("익힌 뼈는 쪼개져 목이나 장을 다치게 할 수 있어요.", FDA),
    HealthTip("사람 진통제(이부프로펜·타이레놀)는 강아지에게 독이 될 수 있어요.", ASPCA),
    HealthTip("소철(사고야자)은 강아지에게 치명적인 식물이에요.", ASPCA),
    HealthTip("무언가 삼킨 것 같다면 억지로 토하게 하지 말고 병원에 먼저 연락하세요.", ASPCA),
    HealthTip("기름진 음식은 췌장염을 일으킬 수 있어요. 식탁 음식은 나누지 마세요.", AKC),
    // Weight and feeding
    HealthTip("간식은 하루 먹는 양의 10%를 넘지 않게 주세요.", WSAVA),
    HealthTip("갈비뼈가 쉽게 만져지고 허리선이 보이면 알맞은 체형이에요.", WSAVA),
    HealthTip("사료 양은 눈대중보다 계량컵이나 저울로 재면 정확해요.", AAHA),
    HealthTip("깨끗한 물은 항상 채워 두고 하루에 한 번 이상 갈아 주세요.", AKC),
    HealthTip("물을 갑자기 많이 마시면 질병 신호일 수 있어요. 병원에 알려 주세요.", AAHA),
    HealthTip("사료를 바꿀 땐 일주일 정도에 걸쳐 조금씩 섞어 바꿔 주세요.", AKC),
    // Teeth, ears, nails, skin
    HealthTip("양치는 매일이 가장 좋아요. 꼭 반려견 전용 치약을 쓰세요.", AVMA),
    HealthTip("사람 치약은 삼키면 위험할 수 있어요. 강아지에게 쓰지 마세요.", AVMA),
    HealthTip("입 냄새가 심해지면 치과 질환 신호일 수 있어요.", AVMA),
    HealthTip("귀에서 냄새가 나거나 자꾸 긁으면 귀 검사를 받아 보세요.", AKC),
    HealthTip("걸을 때 발톱 소리가 나면 발톱을 다듬을 때예요.", AKC),
    HealthTip("발톱 속 분홍색 혈관 앞까지만 조금씩 잘라 주세요.", AKC),
    HealthTip("목욕이나 물놀이 뒤에는 귀와 털을 잘 말려 주세요.", AKC),
    // Health checks and prevention
    HealthTip("건강해 보여도 1년에 한 번은 건강검진을 받아요.", AAHA),
    HealthTip("노령견은 6개월마다 건강검진을 받는 게 좋아요.", AAHA),
    HealthTip("예방접종 일정은 수첩이나 앱에 기록해 두면 놓치지 않아요.", AAHA),
    HealthTip("심장사상충 예방약은 정해진 날짜에 빠짐없이 주세요.", AVMA),
    HealthTip("갑자기 밥을 안 먹거나 계속 토하면 바로 병원에 가세요.", AVMA),
    HealthTip("잇몸이 창백하거나 파랗다면 응급 상황일 수 있어요.", AVMA),
    HealthTip("가까운 24시 동물병원 연락처를 미리 저장해 두세요.", AVMA),
    // Daily life and safety
    HealthTip("2개월 이상 된 반려견은 동물등록이 의무예요.", MAFRA),
    HealthTip("외출할 땐 목줄과 연락처가 적힌 인식표를 함께 해 주세요.", AVMA),
    HealthTip("산책은 운동이자 냄새 맡기 놀이예요. 충분히 맡게 해 주세요.", AKC),
    HealthTip("혼자 있는 시간이 길면 노즈워크 장난감이 지루함을 줄여 줘요.", AKC),
    HealthTip("작은 장난감이나 양말은 삼키기 쉬워요. 바닥에 두지 마세요.", AKC),
    HealthTip("차에 탈 땐 이동장이나 반려견용 안전벨트를 써 주세요.", AVMA),
    // Seasonal
    HealthTip("봄에는 진드기가 많아져요. 산책 후 귀·발가락 사이를 살펴보세요.", AVMA, Season.SPRING),
    HealthTip("풀숲 산책 뒤엔 털을 빗으며 진드기나 풀씨가 붙었는지 확인해요.", AKC, Season.SPRING),
    HealthTip("봄철 꽃가루로 발을 핥거나 긁으면 알레르기일 수 있어요.", AKC, Season.SPRING),
    HealthTip("여름 차 안은 몇 분 만에 위험해져요. 잠깐이라도 두고 내리지 마세요.", AVMA, Season.SUMMER),
    HealthTip("아스팔트에 손등을 7초 대 보세요. 뜨거우면 산책을 미뤄요.", AKC, Season.SUMMER),
    HealthTip("더운 날 산책은 이른 아침이나 해 진 뒤에 해요.", AVMA, Season.SUMMER),
    HealthTip("헐떡임이 심하고 침을 많이 흘리면 열사병을 의심해 시원한 곳으로 옮기세요.", AVMA, Season.SUMMER),
    HealthTip("코가 짧은 견종은 더위에 특히 약해요. 무리한 운동은 피해 주세요.", AVMA, Season.SUMMER),
    HealthTip("모기가 많은 계절엔 심장사상충 예방을 더 꼼꼼히 챙겨요.", AVMA, Season.SUMMER),
    HealthTip("장마철엔 젖은 털을 바로 말려 피부병을 예방해요.", AKC, Season.SUMMER),
    HealthTip("명절 음식(전·갈비·꼬치)은 강아지에게 주지 마세요.", AKC, Season.AUTUMN),
    HealthTip("꼬치 꼬챙이나 이쑤시개를 삼키면 장을 다칠 수 있어요.", AKC, Season.AUTUMN),
    HealthTip("가을엔 털갈이가 많아요. 자주 빗질해 털 뭉침을 막아 주세요.", AKC, Season.AUTUMN),
    HealthTip("떨어진 도토리·은행·버섯은 먹지 않게 산책 중에 살펴보세요.", ASPCA, Season.AUTUMN),
    HealthTip("겨울 산책 뒤엔 발바닥의 제설제를 미지근한 물로 닦아 주세요.", AVMA, Season.WINTER),
    HealthTip("부동액은 단맛이 나지만 아주 적은 양도 치명적이에요.", ASPCA, Season.WINTER),
    HealthTip("난로·전기장판 가까이 오래 있으면 저온 화상을 입을 수 있어요.", AKC, Season.WINTER),
    HealthTip("털이 짧거나 작은 강아지는 추운 날 옷을 입혀 주세요.", AVMA, Season.WINTER),
    HealthTip("추운 날엔 산책 시간을 짧게 나눠 여러 번 나가요.", AVMA, Season.WINTER),
    HealthTip("겨울엔 실내가 건조해요. 물을 잘 마시는지 살펴보세요.", AKC, Season.WINTER),
)

/** The tips that fit a date: all-year tips plus that season's tips. */
fun tipsFor(date: LocalDate, tips: List<HealthTip> = HealthTips): List<HealthTip> {
    val season = Season.of(date)
    return tips.filter { it.season == null || it.season == season }
}

/**
 * One tip per day, the same on every family device: the day number picks from today's list.
 * offset lets the user page to the next tip without changing tomorrow's tip.
 */
fun tipOfTheDay(date: LocalDate, offset: Int = 0, tips: List<HealthTip> = HealthTips): HealthTip {
    val candidates = tipsFor(date, tips)
    require(candidates.isNotEmpty())
    return candidates[Math.floorMod(date.toEpochDay() + offset, candidates.size.toLong()).toInt()]
}
