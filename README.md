# SheetSnap

**SheetSnap** is a 100% offline Android document-to-spreadsheet scanner built with Kotlin and Jetpack Compose. It captures or imports photos of printed or structured tables, detects table grids and cell boundaries using OpenCV, extracts text on-device via ML Kit and Tesseract OCR (English & Tamil), lets you inspect and edit the resulting multi-sheet workbooks, and exports to genuine `.xlsx`, `.csv`, and `.pdf` files.

[![Download APK](https://img.shields.io/github/v/release/t2toni/SheetSnap?label=Download%20APK&color=107C41&style=for-the-badge)](https://github.com/t2toni/SheetSnap/releases/latest)

---

## Download

- **Latest Android APK (v1.0.0):** [Download SheetSnap-v1.0.0.apk](https://github.com/t2toni/SheetSnap/releases/download/v1.0.0/SheetSnap-v1.0.0.apk)
- Or browse all releases on the [GitHub Releases page](https://github.com/t2toni/SheetSnap/releases).
- **Requirements:** Android 8.0+ (API 26 or higher). Enable *"Install unknown apps"* if sideloading directly on your device.

---

## Features

- **100% Offline Processing**: All computer vision, OCR, smart commands, local persistence, and file exports run strictly on-device with no cloud uploads or API keys required.
- **Smart Camera & Gallery Import**:
  - CameraX capture and gallery image import with automatic EXIF orientation handling.
  - Automatic document corner detection, perspective rectification, rotation, blur scoring, and skew estimation (`ImagePreprocessor`).
- **Computer Vision Table Detection**:
  - OpenCV morphological line extraction for single or multi-table bordered documents (`TableStructureDetector`).
  - Geometric row/column clustering fallback for borderless tables (`TableBuilder`).
  - Conservative merged-cell detection validated against OCR token geometry.
- **Multilingual On-Device OCR**:
  - **English**: Google ML Kit Latin Text Recognition (`OcrEngine`).
  - **Tamil & Bilingual (Tamil + English)**: Tesseract4Android using bundled `eng.traineddata` and `tam.traineddata` assets.
- **Interactive Review & Spreadsheet Editor**:
  - Confidence-based highlighting of uncertain cells so you can verify low-confidence extractions alongside the cropped scan (`ReviewScreen`).
  - Full spreadsheet editor (`EditorScreen`) with multi-sheet workbooks, undo/redo stack, row/column insertion & deletion, cell merging/unmerging, formatting (bold, italic, underline, alignment), column width adjustment, search & replace, and duplicate row removal.
  - Multi-page scan appending (merge into an existing sheet or append as a new sheet).
- **Offline Natural-Language Smart Commands**:
  - Transform tables using plain commands via `SmartSheetCommandEngine` (e.g., `"remove empty cells, columns, rows"`, `"remove duplicates"`, `"get columns A and B only"`, `"get first 2 rows"`, `"sort by A desc"`, `"merge col A and B"`, `"replace X with Y"`, `"uppercase"`).
- **Multi-Format Export & Local History**:
  - **XLSX**: Genuine Excel workbooks via Apache POI & Aalto StAX (`XlsxExporter`) with cell types (text, number, currency, date), merged regions, styles, and column widths.
  - **CSV**: Standard UTF-8 CSV export (`CsvExporter`).
  - **PDF**: Paginated A4 landscape PDF rendering (`PdfExporter`).
  - Save directly to any folder via Android's Storage Access Framework (SAF), share via `FileProvider`, and manage past scans in Room-backed History (`HistoryScreen`).

---

## Technology Stack

| Layer | Technologies |
| --- | --- |
| **Language & UI** | Kotlin `1.9.24`, Jetpack Compose (BOM `2024.06.00`), Material 3, Navigation Compose |
| **Android Platform** | AGP `8.5.2`, `compileSdk = 35`, `targetSdk = 34`, `minSdk = 26`, Java 17, KSP `1.9.24-1.0.20` |
| **Camera & Vision** | AndroidX CameraX `1.3.4`, OpenCV Android `4.10.0`, ExifInterface `1.3.7` |
| **Offline OCR** | Google ML Kit Text Recognition `16.0.1`, Tesseract4Android `4.7.0` |
| **Export & Office** | Apache POI `5.2.5` (`poi`, `poi-ooxml`), Aalto XML `1.3.2`, StAX API `1.0-2` |
| **Persistence & Media** | Room `2.6.1`, DataStore Preferences `1.1.1`, DocumentFile `1.0.1`, Gson `2.11.0`, Coil Compose `2.7.0` |
| **Testing** | JUnit 4 `4.13.2`, AndroidX Test JUnit `1.2.1`, Espresso `3.6.1`, Compose UI Test |

---

## Project Structure

```text
.
├── app/
│   ├── build.gradle.kts
│   ├── proguard-rules.pro
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── assets/tessdata/          # Bundled eng & tam Tesseract traineddata
│       │   ├── java/com/sheetsnap/app/
│       │   │   ├── data/                 # Room DB, DAOs, repositories, JSON workbook codec, DataStore settings
│       │   │   ├── export/               # XLSX, CSV, PDF, and Storage Access Framework exporters
│       │   │   ├── model/                # Workbook/sheet/cell models, editor ops, smart command engine
│       │   │   ├── ocr/                  # ML Kit & Tesseract OCR engine, TableBuilder, ValueClassifier
│       │   │   ├── ui/                   # Compose screens, navigation routes, ViewModel, theme, dialogs
│       │   │   └── vision/               # OpenCV image preprocessing & table structure detection
│       │   └── res/                      # App icons, strings, themes, FileProvider paths
│       ├── test/                         # JVM unit tests (SheetSnapUnitTests)
│       └── androidTest/                  # On-device instrumented OCR & export tests
├── gradle/
│   ├── libs.versions.toml                # Version catalog
│   └── wrapper/                          # Gradle wrapper
├── build.gradle.kts
├── gradle.properties
└── settings.gradle.kts
```

---

## Installation & Setup

### Prerequisites

- **Android Studio** (Koala / Ladybug or newer) or **Android SDK Command-Line Tools**
- **JDK 17** or **JDK 21** (configured in `gradle.properties` / Android Studio)
- **Android SDK** with:
  - Compile SDK `35`
  - Build Tools `34.0.0`
  - Minimum device/emulator API level `26` (Android 8.0+)

### Build & Run

1. **Clone the repository**
   ```bash
   git clone https://github.com/t2toni/SheetSnap.git
   cd SheetSnap
   ```

2. **Configure Android SDK path** (handled automatically if opened in Android Studio, or create `local.properties`):
   ```properties
   sdk.dir=/path/to/your/android-sdk
   ```

3. **Build the debug APK**
   ```bash
   ./gradlew assembleDebug
   ```

4. **Install on a connected device or emulator**
   ```bash
   ./gradlew installDebug
   ```

### Running Tests

- **Run JVM unit tests** (value classification, table operations, smart commands, XLSX/CSV export):
  ```bash
  ./gradlew testDebugUnitTest
  ```

- **Run instrumented tests** (end-to-end OpenCV, ML Kit, Tesseract, XLSX/PDF/CSV on an Android device/emulator):
  ```bash
  ./gradlew connectedDebugAndroidTest
  ```

---

## Usage

1. **Launch SheetSnap**: From the Home screen, choose **Scan Document** (CameraX), **Import Image** (Gallery), or **New Blank Sheet**.
2. **Capture & Crop**: Frame the table, capture, and adjust the detected document corners or rotation if needed.
3. **Process & Review**: SheetSnap enhances the image, detects the table grid, runs offline OCR, and highlights low-confidence cells on the **Review** screen.
4. **Edit & Clean**: Open the **Editor** to edit cells, format text, merge/unmerge cells, add pages, or run **Smart Commands** (e.g., removing empty rows/columns or duplicates).
5. **Export**: Open **Export**, select `.xlsx`, `.csv`, or `.pdf`, optionally pick an output folder via Android's folder picker, and save or share the file.
6. **Settings**: Switch OCR language (`English`, `Tamil + English`, `Tamil`), theme mode, auto-enhancement mode, confidence threshold, or default export folder.

---

## Screenshots

| Home & Scan | Spreadsheet Editor | Smart Commands |
| :---: | :---: | :---: |
| ![Home & Scan](docs/screenshots/01_home.png) | ![Spreadsheet Editor](docs/screenshots/02_editor.png) | ![Smart Commands](docs/screenshots/03_smart_commands.png) |

| Export Options | Offline OCR & Settings |
| :---: | :---: |
| ![Export Options](docs/screenshots/04_export.png) | ![Offline OCR & Settings](docs/screenshots/05_settings.png) |
