# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

This is an Android application with JNI (Java Native Interface) integration, combining Kotlin/Java code with native C++ libraries. The project includes advanced kernel-level system call wrappers (KernelPatch supercall interface) alongside a basic JNI example.

**Tech Stack:**
- Android SDK 36 (minSdk 24)
- Kotlin 2.0.21
- Android Gradle Plugin 8.13.1
- CMake 3.22.1 for native builds
- AndroidX libraries with View Binding

## Build Commands

### Standard Build Tasks
```bash
# Build debug APK
./gradlew assembleDebug

# Build release APK
./gradlew assembleRelease

# Install debug APK on connected device
./gradlew installDebug

# Clean build artifacts
./gradlew clean

# Build and run on connected device/emulator
./gradlew installDebug
adb shell am start -n com.example.myapplication/.MainActivity
```

### Testing
```bash
# Run unit tests (local JVM)
./gradlew test

# Run instrumented tests (requires connected device/emulator)
./gradlew connectedAndroidTest

# Run specific test class
./gradlew test --tests "com.example.myapplication.ExampleUnitTest"

# Run specific instrumented test
./gradlew connectedAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.example.myapplication.ExampleInstrumentedTest
```

### Native C++ Development
```bash
# Rebuild native libraries only
./gradlew externalNativeBuildDebug

# Clean native build
./gradlew cleanExternalNativeBuildDebug

# View CMake build output
./gradlew assembleDebug --info | grep -A 50 "Building C/C++"
```

### Useful Debug Commands
```bash
# List all Gradle tasks
./gradlew tasks --all

# Check dependencies
./gradlew dependencies

# Verify NDK is correctly configured
./gradlew :app:externalNativeBuildDebug --dry-run
```

## Architecture Overview

### JNI Integration Pattern

The application follows a standard JNI integration pattern:

1. **Kotlin/Java Layer** (`MainActivity.kt`):
   - Loads native library via `System.loadLibrary("myapplication")` in companion object
   - Declares external functions with `external` keyword
   - Calls native functions like regular Kotlin methods

2. **JNI Bridge** (`native-lib.cpp`):
   - Implements JNI functions with specific naming convention: `Java_<package>_<class>_<method>`
   - Uses JNIEnv* for type conversions between Java and C++
   - Example: `Java_com_example_myapplication_MainActivity_stringFromJNI()`

3. **CMake Build System** (`CMakeLists.txt`):
   - Compiles C++ sources into shared library (`libmyapplication.so`)
   - Links against Android system libraries (`android`, `log`)
   - Gradle automatically packages .so files into APK for all ABIs

### KernelPatch Supercall Interface

The codebase includes advanced kernel-level system call wrappers in `app/src/main/cpp/supercall.h`. This is **not currently integrated** with the main application but provides capabilities for:

- **Kernel Communication**: Check if KernelPatch is installed, send log messages to kernel
- **User Substitution**: Modify thread UIDs/GIDs and SELinux contexts (similar to `su`)
- **Kernel Storage**: Persistent key-value storage in kernel space
- **Kernel Module Management**: Load/unload/control kernel modules (KPM)
- **Security Management**: Superkey authentication, SELinux context manipulation

**Key Architecture Details:**
- Uses syscall number 45 (`__NR_supercall`, repurposed from truncate)
- All operations require a "superkey" or "su" string for authentication
- Commands encoded with version, magic number (0x1158), and command code
- Definitions in `uapi/scdefs.h` specify command codes and data structures

## Code Structure

### Native C++ (`app/src/main/cpp/`)

**native-lib.cpp** - Simple JNI example
- Currently implements one function: `stringFromJNI()` returning "Hello from C++"
- Template for adding new JNI functions

**supercall.h** - KernelPatch syscall wrapper (14.8 KB)
- Complete API for kernel-level operations
- All functions are `static inline` for header-only usage
- Grouped by functionality: su, kstorage, kpm, skey
- See inline documentation for each function's purpose

**uapi/scdefs.h** - System call definitions
- Command codes (0x1000 series hex values)
- Data structures: `su_profile`, `kernel_storage`
- Magic constants: `SUPERCALL_HELLO_MAGIC (0x11581158)`
- Android-specific paths and contexts

**CMakeLists.txt** - Native build configuration
- Project name: "myapplication" (becomes `libmyapplication.so`)
- Currently only compiles `native-lib.cpp`
- Add new .cpp files to `add_library()` source list
- Add new libraries to `target_link_libraries()` as needed

### Android/Kotlin (`app/src/main/`)

**MainActivity.kt**
- Single activity using View Binding
- Loads native library in companion object (runs once when class is loaded)
- Displays result of `stringFromJNI()` in TextView

**AndroidManifest.xml**
- Standard single-activity configuration
- Theme: `Theme.MyApplication` (Material3-based)
- No special permissions declared

### Build Configuration

**app/build.gradle** (Groovy DSL)
- CMake integration via `externalNativeBuild` block
- View Binding enabled
- ProGuard configured but minify disabled in release builds
- Version catalog references (`libs.*`)

**gradle/libs.versions.toml** - Centralized dependency versions
- All library versions managed here
- Referenced in build.gradle as `libs.androidx.core.ktx`, etc.

## Adding New Native Functions

To add a new JNI function:

1. **Declare in Kotlin** (MainActivity.kt):
   ```kotlin
   external fun myNewFunction(param: Int): String
   ```

2. **Implement in C++** (native-lib.cpp):
   ```cpp
   extern "C" JNIEXPORT jstring JNICALL
   Java_com_example_myapplication_MainActivity_myNewFunction(
           JNIEnv* env,
           jobject /* this */,
           jint param) {
       std::string result = "Result: " + std::to_string(param);
       return env->NewStringUTF(result.c_str());
   }
   ```

3. **Add source file to CMake** (if creating new .cpp file):
   ```cmake
   add_library(${CMAKE_PROJECT_NAME} SHARED
           native-lib.cpp
           my_new_file.cpp)
   ```

4. **Rebuild**:
   ```bash
   ./gradlew clean assembleDebug
   ```

**JNI Function Naming Convention:**
```
Java_<package_with_underscores>_<ClassName>_<methodName>
```
Example: `Java_com_example_myapplication_MainActivity_stringFromJNI`

**Common JNI Type Mappings:**
- `jint` ↔ Kotlin `Int`
- `jlong` ↔ Kotlin `Long`
- `jstring` ↔ Kotlin `String`
- `jboolean` ↔ Kotlin `Boolean`
- `jobject` ↔ Kotlin object
- `jintArray` ↔ Kotlin `IntArray`

## Using KernelPatch Supercall Functions

The supercall.h header is included but not currently used. To integrate:

1. **Include the header** in your C++ file:
   ```cpp
   #include "supercall.h"
   ```

2. **Call supercall functions**:
   ```cpp
   // Check if KernelPatch is installed
   const char* key = "your_superkey";
   if (sc_ready(key)) {
       sc_klog(key, "Hello from native code");
   }
   ```

3. **Expose to Kotlin via JNI** if needed:
   ```cpp
   extern "C" JNIEXPORT jboolean JNICALL
   Java_com_example_myapplication_MainActivity_isKernelPatchReady(
           JNIEnv* env, jobject /* this */) {
       return sc_ready("your_key") ? JNI_TRUE : JNI_FALSE;
   }
   ```

**Security Note:** The superkey should never be hardcoded. Consider secure storage mechanisms or runtime configuration.

## Important File Paths

```
app/src/main/
├── java/com/example/myapplication/    # Kotlin/Java source
├── cpp/                                # Native C++ source
│   ├── native-lib.cpp                  # JNI implementations
│   ├── supercall.h                     # KernelPatch API
│   ├── uapi/scdefs.h                   # Syscall definitions
│   └── CMakeLists.txt                  # Native build config
├── res/                                # Android resources
│   ├── layout/activity_main.xml        # Main UI layout
│   ├── values/strings.xml              # String resources
│   └── values/themes.xml               # App theme
└── AndroidManifest.xml                 # App configuration

Build outputs:
app/build/
├── intermediates/cmake/debug/obj/      # Compiled .so libraries
├── outputs/apk/debug/                  # Debug APK
└── outputs/apk/release/                # Release APK
```

## Dependencies

**Core Android:**
- `androidx.core:core-ktx:1.10.1` - Kotlin extensions
- `androidx.appcompat:appcompat:1.6.1` - Backward compatibility
- `androidx.constraintlayout:constraintlayout:2.1.4` - Layout system
- `com.google.android.material:material:1.10.0` - Material Design components

**Testing:**
- `junit:junit:4.13.2` - Unit testing
- `androidx.test.ext:junit:1.1.5` - Android JUnit extensions
- `androidx.test.espresso:espresso-core:3.5.1` - UI testing

## NDK and CMake Configuration

**Required NDK Components:**
- NDK version: Set in `local.properties` or Android Studio settings
- Recommended: NDK 25.x or newer for C++17 support

**CMake Configuration:**
- Version: 3.22.1 (specified in build.gradle)
- Download automatically via Android Studio SDK Manager
- Or install via: Android Studio → SDK Manager → SDK Tools → CMake

**Troubleshooting NDK Issues:**

1. **NDK not found:**
   ```properties
   # Add to local.properties
   ndk.dir=/path/to/Android/Sdk/ndk/25.x.xxxx
   ```

2. **CMake errors:**
   - Ensure CMake 3.22.1 is installed via SDK Manager
   - Check `app/build.gradle` externalNativeBuild block
   - Verify CMakeLists.txt path is correct

3. **Missing native library at runtime:**
   - Check build output: `app/build/intermediates/cmake/debug/obj/`
   - Verify `System.loadLibrary("myapplication")` matches library name
   - Ensure CMake built successfully (check build logs)

## Project-Specific Notes

### Build Configuration Details

- **compileSdk: 36** - Uses Android 15 APIs
- **minSdk: 24** - Supports Android 7.0+ (Nougat)
- **Java 11** - Required for both Kotlin and Java compilation
- **View Binding enabled** - Type-safe view access (no findViewById needed)
- **Non-transitive R classes** - Enabled for better build performance

### Version File

The supercall.h includes `"version"` header which should define:
```cpp
#define MAJOR x
#define MINOR y
#define PATCH z
```

If this file is missing, create it or remove the include if not needed.

### Security Considerations

This codebase includes kernel-level system call wrappers that can:
- Modify process UIDs/GIDs
- Load kernel modules
- Manipulate SELinux contexts
- Access privileged kernel functions

**When working with this code:**
- Understand that supercall functions require root/privileged access
- Never hardcode superkeys or sensitive credentials
- Be aware of Android's security model and SELinux policies
- Test privilege escalation code only on test devices
- Consider implications for app distribution (Play Store policies)

### Gradle Optimization

The project uses Gradle version catalog (libs.versions.toml) for dependency management. To add new dependencies:

1. Add to `gradle/libs.versions.toml`:
   ```toml
   [versions]
   retrofit = "2.9.0"

   [libraries]
   retrofit = { group = "com.squareup.retrofit2", name = "retrofit", version.ref = "retrofit" }
   ```

2. Reference in `app/build.gradle`:
   ```groovy
   dependencies {
       implementation libs.retrofit
   }
   ```
- 内核patch 源码：/Users/xiaoqi/Downloads/KernelPatch ，对应app中使用的supercall