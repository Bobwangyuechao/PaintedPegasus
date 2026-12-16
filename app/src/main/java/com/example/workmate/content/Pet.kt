package com.example.workmate.content

enum class Pet(val label: String, val archiveName: String, val description: String) {
    HORSE("马", "青霆", "灰黑毛色，面部和胸前披有护甲。"),
    DOG("狗", "栗栗", "金毛幼犬，毛色浅金，耳朵柔软下垂。"),
    CAT("猫", "橘月", "银灰虎斑、浅绿色眼睛，尾巴上有深色环纹。"),
    DRAGON("龙", "苍芽", "青鳞金腹、长须鹿角，前爪托着宝珠的东方龙。"),
}

internal val petContours = mapOf(
    Pet.DOG to contour(
        11,42, 16,34, 22,37, 24,47, 34,43, 50,43, 58,38,
        62,27, 69,21, 77,22, 82,31, 83,38, 92,40, 93,46,
        89,51, 79,52, 74,56, 73,69, 74,81, 77,85, 68,88,
        64,84, 63,74, 61,61, 51,64, 43,65, 37,63, 34,73,
        37,83, 32,88, 23,86, 23,80, 25,72, 23,59, 18,53, 13,50,
    ),
    Pet.CAT to contour(
        15,62, 10,53, 11,43, 17,35, 23,34, 28,39, 23,44, 20,50,
        23,55, 30,49, 41,44, 55,45, 61,39, 63,26, 65,18,
        75,27, 80,27, 87,20, 88,24, 89,36, 92,42, 90,50, 81,56,
        76,56, 74,65, 71,72, 73,83, 70,88, 62,87, 60,81, 60,70,
        49,72, 43,69, 43,77, 46,83, 43,88, 34,88, 31,83, 31,75,
        29,71, 22,70,
    ),
    Pet.DRAGON to contour(
        11,59, 16,48, 16,57, 25,57, 34,64, 43,69, 53,69, 60,63,
        59,56, 52,51, 44,46, 41,39, 42,30, 48,23, 56,20,
        63,21, 67,17, 69,11, 72,13, 71,21, 76,21, 81,14, 83,16,
        81,25, 86,29, 91,30, 95,35, 91,39, 85,38, 82,42, 75,42,
        72,39, 67,34, 60,35, 57,40, 62,45, 72,50, 78,57, 79,63,
        75,70, 71,73, 74,77, 80,78, 78,82, 72,82, 67,78, 60,82,
        50,84, 40,81, 34,78, 30,82, 25,82, 26,78, 28,74, 22,69,
        15,68, 9,73, 11,65,
    ),
)

internal val petEyes = mapOf(Pet.DOG to (.762f to .351f), Pet.CAT to (.834f to .407f), Pet.DRAGON to (.817f to .305f))

private fun contour(vararg coordinates: Int): List<Pair<Float, Float>> =
    coordinates.toList().chunked(2).map { (x, y) -> x / 100f to y / 100f }

internal val Pet.modelPath: String
    get() = when (this) {
        Pet.HORSE -> "warhorse/warhorse.glb"
        Pet.CAT -> "pets/cat-entrance.glb"
        else -> "pets/${name.lowercase()}.glb"
    }

internal val Pet.displayScale: Float
    get() = when (this) {
        Pet.HORSE -> HORSE_MODEL_SCALE
        Pet.DOG -> .32f
        Pet.CAT -> .43f
        Pet.DRAGON -> .123f
    }

internal val Pet.roomScale: Float
    get() = when (this) {
        Pet.HORSE -> .46f
        Pet.DOG, Pet.CAT -> 1f
        Pet.DRAGON -> .66f
    }

internal val Pet.trotMetersPerSecond: Float?
    get() = when (this) {
        Pet.DOG -> .48f
        Pet.CAT -> .23f
        else -> null
    }

internal val Pet.lookHeight: Float
    get() = when (this) {
        Pet.HORSE -> .79f
        Pet.DOG -> .426f
        Pet.CAT -> .355f
        Pet.DRAGON -> .92f
    }

internal val Pet.assetCredit: String?
    get() = when (this) {
        Pet.DOG, Pet.CAT -> "3D 模型 · PICO AI 生成"
        Pet.DRAGON -> "3D 模型 · Grab3D · CC0"
        Pet.HORSE -> null
    }

internal val Pet.displayBaseY: Float
    get() = when (this) {
        Pet.HORSE -> HORSE_BASE_Y
        Pet.DOG, Pet.CAT -> -.078f
        Pet.DRAGON -> -.095f
    }

internal val Pet.approachEndZ: Float
    get() = when (this) {
        Pet.HORSE -> APPROACH_END_Z
        Pet.DOG, Pet.CAT -> -.025f
        Pet.DRAGON -> -.055f
    }

internal val Pet.displayFacingYaw: Float
    get() = when (this) {
        Pet.HORSE -> -31f
        Pet.DOG -> -26f
        Pet.CAT -> -23f
        Pet.DRAGON -> -34f
    }

/** Authored in-place gait speed, measured from the paw joints in the contact phase. */
internal val Pet.gaitMetersPerSecond: Float
    get() = when (this) {
        Pet.HORSE -> .78f
        Pet.DOG -> .260f
        Pet.CAT -> .112f
        Pet.DRAGON -> .47f
    }

internal val Pet.walkSpeedMultiplier: Float
    get() = when (this) {
        Pet.CAT -> 2.05f
        Pet.DOG -> 1.85f
        else -> 1f
    }
