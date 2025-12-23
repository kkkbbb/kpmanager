# KPM 加载模块失败 -1 问题解析

## 问题现象
```
Failed to load module: -1
```

## 根本原因

通过分析 KernelPatch 源码 (`kernel/patch/common/supercall.c`)，发现返回 -1 (EPERM) 的原因：

### 代码逻辑（supercall.c）

```c
// 第 333 行：KPM 操作前的关键检查
if (!is_key_auth) return -EPERM;  // 返回 -1

// 第 386-392 行：密钥认证逻辑
int is_key_auth = 0;

if (!auth_superkey(key)) {
    is_key_auth = 1;  // 认证成功
} else if (!strcmp("su", key)) {
    // 使用 "su" 密钥需要 su 权限
} else {
    return;  // 密钥错误直接返回
}
```

### 密钥验证函数（predata.c）

```c
int auth_superkey(const char *key)
{
    int rc = 0;
    for (int i = 0; superkey[i]; i++) {
        rc |= (superkey[i] ^ key[i]);  // 逐字符 XOR 比较
    }
    if (!rc) goto out;  // rc=0 表示完全匹配
    // ...
    return !!rc;  // 返回 0 表示成功，非 0 表示失败
}
```

## 结论

**你的设备 KernelPatch 超级密钥不是 "wwb"！**

应用硬编码使用密钥 `"wwb"`，但设备实际密钥不同，导致：
1. `auth_superkey("wwb")` 返回非 0（失败）
2. `is_key_auth` 保持为 0
3. 所有 KPM 操作在第 333 行被拒绝，返回 -EPERM (-1)

---

## 解决方案

### 方案 1：查看设备实际密钥（推荐）

#### 方法 1.1：通过应用日志查看

1. 安装新版 APK
2. 启动应用
3. 查看 logcat 日志：
```bash
adb logcat -s KPM KPM_JNI | grep superkey
```

应用会尝试获取并显示实际密钥：
```
KPM: Retrieved actual superkey from device: [实际密钥]
KPM: WARNING: Your device superkey is '[实际密钥]', but app is using 'wwb'
```

#### 方法 1.2：通过内核日志查看

```bash
adb shell su -c "dmesg | grep 'gen rand key'"
```

输出示例：
```
gen rand key: YourActualKey123
```

#### 方法 1.3：使用 KernelPatch 官方工具

如果你有 kptools：
```bash
./kptools -k su
```

### 方案 2：修改应用密钥

在 `ComposeKpmManager.kt` 中修改：

```kotlin
class KpmViewModel : ViewModel() {
    private val SUPERKEY = "YourActualKey"  // 改为实际密钥
```

然后重新编译：
```bash
./gradlew assembleDebug
```

### 方案 3：重置设备密钥（需要 root）

如果你确实想用 "wwb" 作为密钥：

```bash
# 使用 KernelPatch 官方工具或者通过 supercall 设置
# 注意：这需要 root 权限或当前正确的密钥
```

---

## 技术细节

### KernelPatch 密钥机制

1. **密钥来源**（predata.c 第 109 行）：
   ```c
   superkey = (char *)start_preset.superkey;
   ```
   密钥在 KernelPatch 编译/安装时设置

2. **随机密钥生成**（predata.c 第 126-134 行）：
   如果未设置密钥，会生成 16 位随机密钥

3. **认证流程**：
   - 用户调用 supercall 时传入密钥
   - 内核通过 `auth_superkey()` 验证
   - 只有验证通过才允许执行 KPM 操作

### 为什么需要正确密钥？

KernelPatch 使用密钥作为安全机制：
- 防止未授权应用加载内核模块
- 保护系统安全
- 只有知道正确密钥的应用才能执行敏感操作

---

## 新版本改进

新版本 APK 已添加以下功能：

1. **自动检测密钥**：启动时尝试获取实际密钥
2. **详细日志**：清楚显示密钥不匹配的原因
3. **错误提示**：明确告知用户问题所在

### 日志输出示例

```
KPM_JNI: Checking KernelPatch ready with key: wwb
KPM_JNI: KernelPatch NOT READY! This means:
KPM_JNI:   1. KernelPatch is not installed on this device
KPM_JNI:   2. The superkey 'wwb' is incorrect
KPM_JNI:   3. KernelPatch service is not running
KPM: Retrieved actual superkey from device: ActualKey123
KPM: WARNING: Your device superkey is 'ActualKey123', but app is using 'wwb'
KPM: Please update SUPERKEY in KpmViewModel to match your device!
```

---

## 快速检查清单

- [ ] 安装最新版 APK
- [ ] 查看启动日志获取实际密钥
- [ ] 修改 `KpmViewModel.SUPERKEY` 为实际密钥
- [ ] 重新编译安装
- [ ] 验证连接状态显示 "Connected to KernelPatch"
- [ ] 尝试加载模块

---

## 常见问题

### Q: 为什么之前硬编码 "wwb"？
A: 这是示例密钥，实际密钥因设备而异。

### Q: 如果不知道密钥怎么办？
A:
1. 查看内核日志 `dmesg | grep superkey`
2. 使用新版 APK 自动检测
3. 联系设备刷入 KernelPatch 的人

### Q: 能否不用密钥？
A: 不能，这是 KernelPatch 的安全机制。

### Q: "su" 密钥是什么？
A: 特殊密钥，允许有 su 权限的 uid 执行部分操作。

---

## 相关文件

- `kernel/patch/common/supercall.c` - supercall 主处理逻辑
- `kernel/base/predata.c` - 密钥认证实现
- `app/src/main/java/.../ComposeKpmManager.kt` - 应用密钥配置

