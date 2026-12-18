# SnowSalt ❄️🧂

노면 사진을 찍으면 **제설제를 뿌려야 할 곳 / 안 뿌려도 되는 곳 / 뿌리면 안 되는 곳**을 격자로 나눠 표시해 주는 안드로이드 앱입니다.

> 🚧 개발 초기 단계입니다. 지금은 AI 모델 대신 **색 기반 임시 분류기**로 동작합니다.

## 동작 방식

```
촬영 → 6×8 격자로 분할 → 칸마다 노면 상태 분류 → 색칠 + 칸 수 표시
```

| 색 | 판정 | 예시 |
|---|---|---|
| 🔴 빨강 | 뿌림 | 눈, 살얼음, 압설 |
| 🟢 초록 | 안 뿌림 | 건조 노면, 젖은 노면 |
| ⚫ 회색 | 뿌리면 안 됨 | 잔디, 흙, 화단 |

## 현재 상태

- [x] CameraX 촬영 + 미리보기 격자선
- [x] 격자 분할과 칸별 결과 화면
- [x] 분류기 인터페이스 (`TileClassifier`)
- [ ] 티처블 머신 TFLite 모델 연결
- [ ] 칸 면적과 기준표로 살포량(g/m²) 계산
- [ ] 기온·노면 온도 반영 (블랙아이스 대비)

### 임시 분류기 (`FakeColorClassifier`)

모델이 준비되기 전까지 칸의 평균 색만 보고 판정합니다.

- 밝고 무채색 → 뿌림
- 초록이 강함 → 뿌리면 안 됨
- 나머지 → 안 뿌림

흰 벽도 "뿌림"으로 나오는 수준이니 화면 흐름을 확인하는 용도로만 쓰세요.

## 구조

```
app/src/main/java/com/kljj04/snowsalt/
├── MainActivity.kt          # 권한 → 카메라 → 결과 화면 (Compose)
└── analysis/
    └── TileClassifier.kt    # SurfaceClass, TileClassifier, 임시 분류기, classifyGrid()
```

새 분류기는 `TileClassifier`를 구현하고 `MainActivity.kt`의 `FakeColorClassifier` 자리에 넣으면 됩니다.

```kotlin
fun interface TileClassifier {
    fun classify(tile: Bitmap): SurfaceClass
}
```

## 빌드

- Android Studio (AGP 9.5, Kotlin 2.2)
- minSdk 26 (Android 8.0) / targetSdk 37
- CameraX 1.7.0, Jetpack Compose

```bash
./gradlew :app:installDebug
```

에뮬레이터 카메라는 가상 장면이라, 실제 노면으로 테스트하려면 실기기를 쓰세요.

## 학습 데이터 계획

- 직접 촬영한 노면 사진을 격자 조각으로 잘라 클래스별로 정리
- 참고 데이터셋: [RSCD (Road Surface Classification Dataset)](https://thu-rsxd.com/rscd/)
  - **CC BY-NC (비상업용)** 조건이므로, 상업적으로 배포할 모델에는 사용하지 않습니다.
  - 차도 위주라 화단, 잔디, 배수구 같은 클래스는 직접 수집해야 합니다.
