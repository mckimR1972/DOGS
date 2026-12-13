package com.teamdogs.dogs.tips

import com.teamdogs.dogs.localized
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

val HealthTipNotice get() = localized("일반적인 정보예요. 이상 증상이 있으면 수의사와 상담해 주세요.", "For general information only. Ask your vet about any symptoms.")

private val ASPCA get() = localized("ASPCA 동물 독성 센터", "ASPCA Animal Poison Control Center")
private val AVMA get() = localized("미국수의사회(AVMA)", "American Veterinary Medical Association")
private val AKC get() = localized("미국켄넬클럽(AKC)", "American Kennel Club")
private val AAHA get() = localized("미국동물병원협회(AAHA)", "American Animal Hospital Association")
private val WSAVA get() = localized("세계소동물수의사회(WSAVA)", "World Small Animal Veterinary Association")
private val FDA get() = localized("미국 식품의약국(FDA)", "US Food and Drug Administration")
private val MAFRA get() = localized("농림축산식품부", "Korean Ministry of Agriculture, Food and Rural Affairs")

val HealthTips: List<HealthTip> get() = listOf(
    // Food and poisons
    HealthTip(localized("초콜릿은 강아지에게 독이에요. 다크 초콜릿일수록 더 위험해요.", "Chocolate is toxic to dogs. Darker chocolate is more dangerous."), ASPCA),
    HealthTip(localized("포도와 건포도는 적은 양도 신장을 손상시킬 수 있어요.", "Even a few grapes or raisins can harm your dog’s kidneys."), ASPCA),
    HealthTip(localized("양파·마늘·파·부추는 익혀도 적혈구를 손상시킬 수 있어요.", "Onions, garlic, scallions and chives can damage red blood cells even when cooked."), ASPCA),
    HealthTip(localized("자일리톨이 든 껌·사탕은 아주 적은 양도 위험해요.", "Even a little gum or candy with xylitol can be dangerous."), FDA),
    HealthTip(localized("마카다미아는 강아지에게 구토·떨림·무기력을 일으킬 수 있어요.", "Macadamia nuts can cause vomiting, tremors and weakness."), ASPCA),
    HealthTip(localized("커피·에너지음료 속 카페인은 강아지에게 위험해요.", "Caffeine in coffee and energy drinks is dangerous for dogs."), ASPCA),
    HealthTip(localized("술은 소량이어도 강아지에게 위험해요. 손 닿지 않게 두세요.", "Keep alcohol out of reach. Even small amounts can harm dogs."), ASPCA),
    HealthTip(localized("익힌 뼈는 쪼개져 목이나 장을 다치게 할 수 있어요.", "Cooked bones can splinter and injure the throat or gut."), FDA),
    HealthTip(localized("사람 진통제(이부프로펜·타이레놀)는 강아지에게 독이 될 수 있어요.", "Human pain relievers like ibuprofen and acetaminophen can poison dogs."), ASPCA),
    HealthTip(localized("소철(사고야자)은 강아지에게 치명적인 식물이에요.", "Sago palms can be fatal to dogs."), ASPCA),
    HealthTip(localized("무언가 삼킨 것 같다면 억지로 토하게 하지 말고 병원에 먼저 연락하세요.", "If your dog swallowed something, call a vet before trying to induce vomiting."), ASPCA),
    HealthTip(localized("기름진 음식은 췌장염을 일으킬 수 있어요. 식탁 음식은 나누지 마세요.", "Fatty food can cause pancreatitis. Avoid table scraps."), AKC),
    // Weight and feeding
    HealthTip(localized("간식은 하루 먹는 양의 10%를 넘지 않게 주세요.", "Keep treats to 10% or less of daily food intake."), WSAVA),
    HealthTip(localized("갈비뼈가 쉽게 만져지고 허리선이 보이면 알맞은 체형이에요.", "A visible waist and ribs you can easily feel suggest a healthy weight."), WSAVA),
    HealthTip(localized("사료 양은 눈대중보다 계량컵이나 저울로 재면 정확해요.", "Use a measuring cup or scale for accurate portions."), AAHA),
    HealthTip(localized("깨끗한 물은 항상 채워 두고 하루에 한 번 이상 갈아 주세요.", "Keep fresh water available and replace it at least daily."), AKC),
    HealthTip(localized("물을 갑자기 많이 마시면 질병 신호일 수 있어요. 병원에 알려 주세요.", "Sudden thirst can signal illness. Tell your vet."), AAHA),
    HealthTip(localized("사료를 바꿀 땐 일주일 정도에 걸쳐 조금씩 섞어 바꿔 주세요.", "Switch foods gradually over about a week."), AKC),
    // Teeth, ears, nails, skin
    HealthTip(localized("양치는 매일이 가장 좋아요. 꼭 반려견 전용 치약을 쓰세요.", "Brush daily with toothpaste made for dogs."), AVMA),
    HealthTip(localized("사람 치약은 삼키면 위험할 수 있어요. 강아지에게 쓰지 마세요.", "Human toothpaste can be dangerous if swallowed. Don’t use it on dogs."), AVMA),
    HealthTip(localized("입 냄새가 심해지면 치과 질환 신호일 수 있어요.", "Worsening bad breath can signal dental disease."), AVMA),
    HealthTip(localized("귀에서 냄새가 나거나 자꾸 긁으면 귀 검사를 받아 보세요.", "Have your dog’s ears checked if they smell or your dog keeps scratching."), AKC),
    HealthTip(localized("걸을 때 발톱 소리가 나면 발톱을 다듬을 때예요.", "Clicking nails during walks may need trimming."), AKC),
    HealthTip(localized("발톱 속 분홍색 혈관 앞까지만 조금씩 잘라 주세요.", "Trim a little at a time, stopping before the pink quick."), AKC),
    HealthTip(localized("목욕이나 물놀이 뒤에는 귀와 털을 잘 말려 주세요.", "Dry ears and fur well after baths or swimming."), AKC),
    // Health checks and prevention
    HealthTip(localized("건강해 보여도 1년에 한 번은 건강검진을 받아요.", "Schedule an annual checkup even if your dog seems healthy."), AAHA),
    HealthTip(localized("노령견은 6개월마다 건강검진을 받는 게 좋아요.", "Senior dogs benefit from a checkup every six months."), AAHA),
    HealthTip(localized("예방접종 일정은 수첩이나 앱에 기록해 두면 놓치지 않아요.", "Track vaccinations in a notebook or app."), AAHA),
    HealthTip(localized("심장사상충 예방약은 정해진 날짜에 빠짐없이 주세요.", "Give heartworm prevention on schedule."), AVMA),
    HealthTip(localized("갑자기 밥을 안 먹거나 계속 토하면 바로 병원에 가세요.", "See a vet immediately for sudden appetite loss or repeated vomiting."), AVMA),
    HealthTip(localized("잇몸이 창백하거나 파랗다면 응급 상황일 수 있어요.", "Pale or blue gums may signal an emergency."), AVMA),
    HealthTip(localized("가까운 24시 동물병원 연락처를 미리 저장해 두세요.", "Save the number of a nearby 24-hour animal hospital."), AVMA),
    // Daily life and safety
    HealthTip(localized("2개월 이상 된 반려견은 동물등록이 의무예요.", "In Korea, dogs aged two months and older must be registered."), MAFRA),
    HealthTip(localized("외출할 땐 목줄과 연락처가 적힌 인식표를 함께 해 주세요.", "Use a leash and an ID tag with contact details outdoors."), AVMA),
    HealthTip(localized("산책은 운동이자 냄새 맡기 놀이예요. 충분히 맡게 해 주세요.", "Walks are also a chance to explore. Allow plenty of sniffing."), AKC),
    HealthTip(localized("혼자 있는 시간이 길면 노즈워크 장난감이 지루함을 줄여 줘요.", "Scent games can reduce boredom when dogs spend time alone."), AKC),
    HealthTip(localized("작은 장난감이나 양말은 삼키기 쉬워요. 바닥에 두지 마세요.", "Keep small toys and socks off the floor to prevent swallowing."), AKC),
    HealthTip(localized("차에 탈 땐 이동장이나 반려견용 안전벨트를 써 주세요.", "Use a carrier or dog seat belt in the car."), AVMA),
    // Seasonal
    HealthTip(localized("봄에는 진드기가 많아져요. 산책 후 귀·발가락 사이를 살펴보세요.", "Ticks are common in spring. Check ears and between toes after walks."), AVMA, Season.SPRING),
    HealthTip(localized("풀숲 산책 뒤엔 털을 빗으며 진드기나 풀씨가 붙었는지 확인해요.", "Brush after walks in tall grass to check for ticks and seeds."), AKC, Season.SPRING),
    HealthTip(localized("봄철 꽃가루로 발을 핥거나 긁으면 알레르기일 수 있어요.", "Paw licking or scratching in spring may signal a pollen allergy."), AKC, Season.SPRING),
    HealthTip(localized("여름 차 안은 몇 분 만에 위험해져요. 잠깐이라도 두고 내리지 마세요.", "Cars heat up in minutes. Never leave your dog inside in summer."), AVMA, Season.SUMMER),
    HealthTip(localized("아스팔트에 손등을 7초 대 보세요. 뜨거우면 산책을 미뤄요.", "Test pavement with the back of your hand for seven seconds. If it’s hot, wait."), AKC, Season.SUMMER),
    HealthTip(localized("더운 날 산책은 이른 아침이나 해 진 뒤에 해요.", "On hot days, walk early or after sunset."), AVMA, Season.SUMMER),
    HealthTip(localized("헐떡임이 심하고 침을 많이 흘리면 열사병을 의심해 시원한 곳으로 옮기세요.", "Heavy panting and drooling may signal heatstroke. Move to a cool place."), AVMA, Season.SUMMER),
    HealthTip(localized("코가 짧은 견종은 더위에 특히 약해요. 무리한 운동은 피해 주세요.", "Short-nosed dogs overheat easily. Avoid strenuous exercise."), AVMA, Season.SUMMER),
    HealthTip(localized("모기가 많은 계절엔 심장사상충 예방을 더 꼼꼼히 챙겨요.", "Stay on schedule with heartworm prevention during mosquito season."), AVMA, Season.SUMMER),
    HealthTip(localized("장마철엔 젖은 털을 바로 말려 피부병을 예방해요.", "Dry wet fur promptly in rainy weather to help prevent skin problems."), AKC, Season.SUMMER),
    HealthTip(localized("명절 음식(전·갈비·꼬치)은 강아지에게 주지 마세요.", "Keep holiday foods like fritters, ribs and skewers away from dogs."), AKC, Season.AUTUMN),
    HealthTip(localized("꼬치 꼬챙이나 이쑤시개를 삼키면 장을 다칠 수 있어요.", "Swallowed skewers and toothpicks can injure the intestines."), AKC, Season.AUTUMN),
    HealthTip(localized("가을엔 털갈이가 많아요. 자주 빗질해 털 뭉침을 막아 주세요.", "Brush often during fall shedding to prevent mats."), AKC, Season.AUTUMN),
    HealthTip(localized("떨어진 도토리·은행·버섯은 먹지 않게 산책 중에 살펴보세요.", "Watch for acorns, ginkgo fruit and mushrooms on walks. Keep dogs from eating them."), ASPCA, Season.AUTUMN),
    HealthTip(localized("겨울 산책 뒤엔 발바닥의 제설제를 미지근한 물로 닦아 주세요.", "Rinse deicer off paws with lukewarm water after winter walks."), AVMA, Season.WINTER),
    HealthTip(localized("부동액은 단맛이 나지만 아주 적은 양도 치명적이에요.", "Antifreeze tastes sweet but even a little can be fatal."), ASPCA, Season.WINTER),
    HealthTip(localized("난로·전기장판 가까이 오래 있으면 저온 화상을 입을 수 있어요.", "Prolonged exposure to heaters or electric blankets can cause burns."), AKC, Season.WINTER),
    HealthTip(localized("털이 짧거나 작은 강아지는 추운 날 옷을 입혀 주세요.", "Give small or short-haired dogs a coat on cold days."), AVMA, Season.WINTER),
    HealthTip(localized("추운 날엔 산책 시간을 짧게 나눠 여러 번 나가요.", "Take several short walks on cold days."), AVMA, Season.WINTER),
    HealthTip(localized("겨울엔 실내가 건조해요. 물을 잘 마시는지 살펴보세요.", "Indoor air is dry in winter. Check that your dog drinks enough."), AKC, Season.WINTER),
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
