# 第三方组件声明

本仓库只包含棋弈五子棋的应用源码，**不包含**任何第三方引擎二进制或神经网络权重。

## Rapfi

- 上游：https://github.com/dhbloo/rapfi
- 参考提交：`3c94c2a976f24a0dd1c5517623e9ab6fffe66bd7`
- 许可：GNU GPL v3
- 本应用通过独立子进程调用 Rapfi（Piskvork / Yixin 协议），未把其源码静态链接进应用。
- 若你自行构建并分发包含 Rapfi 二进制的 APK，需要遵守 GPLv3：随二进制提供许可证与完整对应源码（含你所做的修改）。本仓库不提供该二进制。

## Rapfi Networks 权重

- 上游：https://github.com/dhbloo/rapfi-networks
- 参考提交：`e32ad77a5364363b3e3a02b3f9e8610ade19ea98`
- 许可：CC0 1.0 Universal
- 权重文件（`*.lz4`、`*.bin`）未包含在本仓库。

## 应用自身

应用源码采用 MIT 许可，见 `LICENSE`。第三方组件仍分别适用其自身许可。
