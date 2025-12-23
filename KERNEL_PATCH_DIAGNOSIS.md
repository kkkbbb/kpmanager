# Kernel Patch Superkey 诊断指南

## 问题：Patch 时使用 -s wwb，但运行时 superkey 不对

---

## 步骤 1：确认 Patch 是否成功写入

### 检查 patched kernel 的 superkey

```bash
# 查看 patched kernel image 的信息
kptools -l -i kernel_patched

# 输出应该包含：
# superkey: wwb
# 如果没有显示或显示为空，说明 patch 时就有问题
```

---

## 步骤 2：检查你的完整流程

### 常见错误流程 1：重新压缩导致破坏

```bash
# ❌ 错误流程
unpack_bootimg.py --boot_img boot.img  # 提取，kernel 可能是压缩的
gunzip kernel.gz  # 解压
kptools -p -i kernel -k kpimg -s wwb -o kernel_patched  # patch 解压后的
gzip kernel_patched  # 重新压缩 ⚠️ 问题在这里！
repack_bootimg.py --kernel kernel_patched.gz ...  # 打包
```

**问题**：重新压缩会改变文件结构，可能破坏 kpimg preset。

### 正确流程 1：不要重新压缩

```bash
# ✓ 正确流程（如果原 kernel 是压缩的）
unpack_bootimg.py --boot_img boot.img  # 提取 kernel.gz
gunzip kernel.gz  # 解压得到 kernel
kptools -p -i kernel -k kpimg -s wwb -o kernel_patched  # patch
# 不要重新压缩！直接打包：
repack_bootimg.py --kernel kernel_patched ...  # 打包时不压缩
```

或者：

```bash
# ✓ 正确流程（patch 压缩的 kernel）
unpack_bootimg.py --boot_img boot.img  # 提取 kernel.gz
kptools -p -i kernel.gz -k kpimg -s wwb -o kernel_patched.gz  # 直接 patch 压缩文件
repack_bootimg.py --kernel kernel_patched.gz ...  # 打包
```

**注意**：某些 kptools 版本可能不支持直接 patch 压缩 kernel，需要先解压。

---

## 步骤 3：检查是否被其他工具修改

### 常见问题：Magisk 或其他工具覆盖

```bash
# 如果你的流程是：
1. kptools patch kernel
2. 打包成 boot.img
3. 用 Magisk patch boot.img  # ⚠️ Magisk 可能破坏 KernelPatch

# 或者：
1. 用 Magisk patch boot.img
2. 提取 kernel
3. kptools patch kernel  # ⚠️ Magisk 修改过的 kernel 可能有问题
4. 重新打包
```

**解决方案**：
- **先** patch kernel with KernelPatch
- **后** 处理 Magisk（如果需要）
- 或者使用 APatch（集成方案）

---

## 步骤 4：验证 boot.img 中的 kernel

### 提取并检查最终 boot.img 中的 kernel

```bash
# 1. 从设备提取当前使用的 boot.img
adb shell su -c "dd if=/dev/block/by-name/boot of=/sdcard/boot_current.img"
adb pull /sdcard/boot_current.img

# 2. 解包
unpack_bootimg.py --boot_img boot_current.img --out ./extracted/

# 3. 检查 kernel
kptools -l -i ./extracted/kernel

# 应该显示：
# superkey: wwb
# 如果不是，说明打包/刷入过程有问题
```

---

## 步骤 5：设备运行时验证

### 方法 1：查看 dmesg

```bash
# 内核启动日志会显示实际使用的 superkey
adb shell su -c "dmesg | grep 'gen rand key'"

# 输出应该是：
# [    0.xxx] gen rand key: wwb

# 如果是其他随机字符串，说明：
# 1. Kernel 中 superkey 字段为空（长度=0）
# 2. 内核生成了随机密钥
```

### 方法 2：使用你的 App

```bash
# 安装你的 app（已集成检测功能）
adb install -r app/build/outputs/apk/debug/app-debug.apk

# 查看日志
adb logcat -s KPM KPM_JNI | grep -E "superkey|ready"

# 会显示：
# KPM: Retrieved actual superkey from device: [实际密钥]
```

---

## 常见原因总结

| 原因 | 症状 | 解决方法 |
|------|------|----------|
| 重新压缩 kernel | superkey 随机 | 不要重新压缩 patched kernel |
| Patch 了压缩的 kernel 但解压后打包 | superkey 随机 | 保持压缩状态一致 |
| 使用错误的 preset 偏移 | superkey 随机 | 重新 patch 原始 kernel |
| Magisk 覆盖 | superkey 随机 | KernelPatch 在 Magisk 之后 |
| 多次 patch | superkey 被清零 | 从原始 kernel 重新开始 |
| 打包工具修改 kernel 头部 | superkey 随机 | 使用兼容的打包工具 |

---

## 推荐的完整流程

### Android 设备（推荐使用 APatch）

```bash
# APatch 是 KernelPatch 的 Android 集成方案
# 自动处理所有 kernel patch 和打包问题
# 不需要手动 patch kernel
```

### 手动 Patch（高级用户）

```bash
# 1. 获取原始 boot.img
adb pull /dev/block/by-name/boot boot_original.img

# 2. 解包（记录压缩格式）
unpack_bootimg.py --boot_img boot_original.img --out ./work/
# 查看 kernel 是否压缩：
file ./work/kernel  # 会显示 gzip/lz4/等

# 3A. 如果是压缩的，解压
gunzip ./work/kernel.gz -c > ./work/kernel_uncompressed

# 3B. Patch 解压后的 kernel
kptools -p -i ./work/kernel_uncompressed -k kpimg -s wwb -o ./work/kernel_patched

# 4. 打包（不要重新压缩！）
# 修改 repack 脚本，使用 kernel_patched 而不是压缩版本
# 或者使用支持未压缩 kernel 的设备

# 5. 刷入
fastboot flash boot boot_new.img
```

### 验证成功标志

```bash
# 成功的标志：
1. kptools -l -i kernel_patched 显示 superkey: wwb
2. dmesg 显示 gen rand key: wwb
3. 你的 app 能成功连接并加载模块
```

---

## 快速修复

如果设备已刷入，最快的修复方法：

```bash
# 1. 从设备提取 boot
adb shell su -c "dd if=/dev/block/by-name/boot of=/sdcard/boot.img"
adb pull /sdcard/boot.img

# 2. 直接重置 superkey
kptools -r -i boot.img -s wwb -o boot_fixed.img

# 3. 刷回
fastboot flash boot boot_fixed.img
# 或
adb shell su -c "dd if=/sdcard/boot_fixed.img of=/dev/block/by-name/boot"
```

---

## 下一步

根据上述步骤诊断后：

1. 如果 `kptools -l -i kernel_patched` 显示 superkey 正确
   → 问题在打包/刷入环节

2. 如果 `kptools -l -i kernel_patched` 显示 superkey 为空
   → 问题在 patch 环节，检查 kptools 参数

3. 如果 `dmesg` 显示随机密钥
   → Kernel 中 superkey 字段确实为空，重新 patch

4. 如果所有工具都显示 wwb，但 app 无法连接
   → 可能是其他问题（权限、SELinux 等）
