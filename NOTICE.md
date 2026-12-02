# Notices

Kilo
Copyright (C) 2026 Kilo contributors

This program is free software: you can redistribute it and/or modify it under the terms of the
GNU Affero General Public License as published by the Free Software Foundation, either version 3
of the License, or (at your option) any later version.

This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without
even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
Affero General Public License for more details. The full text is in [LICENSE](LICENSE).

## Name and icon

As an additional term under section 7(e) of the AGPL, this license grants no rights in the Kilo
name or the Kilo app icons. A modified version you distribute needs a name and icon of its own.

## openGym (AGPL-3.0-or-later)

<https://github.com/DuarteSantos8/openGym>

- The training logic in `shared/src/commonMain/kotlin/app/kilo/domain/training/` (progression
  policies, set types, RIR/RPE, one-rep max, bars, plates and dumbbells, schedule) is ported to
  Kotlin from openGym's code.
- The exercise library (`shared/src/commonMain/composeResources/files/exercises.json`, built by
  `scripts/build_exercises.py`) comes from openGym's `catalogue/`: names, muscles, equipment,
  instructions and the Chinese translation. The texts of the 1,324 entries openGym marks
  `"textSource": "exercisedb"` originate from ExerciseDB v1 by AscendAPI and reached openGym through
  [hasaneyldrm/exercises-dataset](https://github.com/hasaneyldrm/exercises-dataset) under the MIT
  licence below. The rest of the catalogue is openGym's, under the AGPL.
- openGym's exercise stills and animations (© Gym visual) are **not** part of Kilo and are not
  covered by any licence in this repository.

```
MIT License

Copyright (c) 2026 Hasan Emir Yıldırım

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation and data files (the "Software"),
to deal in the Software without restriction, including without limitation the
rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
sell copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## openScale (GPL-3.0-or-later)

<https://github.com/oliexdev/openScale>

- `shared/src/commonMain/kotlin/app/kilo/domain/scale/S400BodyComposition.kt` is copied unchanged
  from openScale v3.1.4 (Copyright (C) 2026 Dany Mestas) and keeps its GPL header. Section 13 of
  the GPL v3 and of the AGPL v3 allows combining the two.
- The Xiaomi S400 test adverts in `ScaleTest.kt` come from openScale's tests, which take them from
  [mi-scale-exporter](https://github.com/lswiderski/MiScaleBodyComposition).

## Other bundled material

| What | Where | Source | Terms |
|---|---|---|---|
| Exercise photos | `composeResources/files/photos/` | [free-exercise-db](https://github.com/yuhonas/free-exercise-db) | Unlicense, public domain (`third_party/free-exercise-db/LICENSE`) |
| Muscle map outlines | `composeResources/files/body_map.json` | [MuscleMap](https://github.com/melihcolpan/MuscleMap) by Melih Colpan | MIT (`third_party/musclemap/LICENSE`) |
| Interface icons | `ui/theme/KiloIcons.kt` | [Lucide](https://lucide.dev) | ISC (`third_party/lucide/LICENSE`) |
| AI provider marks | `ui/theme/ProviderIcons.kt` | [Lobe Icons](https://github.com/lobehub/lobe-icons) | MIT (`third_party/lobe-icons/`); the marks are trademarks of their owners |
| Number font | `composeResources/font/` | Space Grotesk | SIL Open Font License 1.1 (`third_party/space-grotesk/OFL.txt`) |
| Nutrition data | `food-lib/`, `composeResources/files/foods.json` | [USDA FoodData Central](https://fdc.nal.usda.gov) | Public domain; dishes are calculated from it by recipe (`food-lib/sources.json`) |
| Food pictures | `composeResources/files/food_images/` | Generated with Google Gemini | Model and prompt per picture in `food-lib/credits.json` |

Libraries pulled in by Gradle (Kotlin, AndroidX, Compose Multiplatform, Room, Ktor, kotlinx, Haze
and others, listed in `gradle/libs.versions.toml`) keep their own licences.
