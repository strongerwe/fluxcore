# 商品中心 v1 · 商城搜索框复审

R-05 / BUG-003 已验收，已关闭。2026-12-18，用户确认本项与[第二轮评审](review-v2.md)中的 BUG-001、BUG-002 均已验证通过。本次仅调整 Mall 共享搜索栏以及桌面 Banner 文案区宽度，不改变搜索参数和接口。

[修复前](evidence/search/before.png)输入框受全局 10px 底部间距影响，中心比按钮高 5px，焦点描边伸入按钮区域。现在输入框与按钮同高，局部清除外边距，外层用 focus-within 绘制统一轮廓，键盘聚焦按钮时使用内描边。桌面 Banner 将文案区限制为 43%，给右侧插画留出空间。Admin 搜索为分离式控件，不套用本次样式。

[手机 Banner](evidence/search/375-banner1.png) · [断点上方](evidence/search/721-banner1.png) · [商品列表](evidence/search/375-list.png)

见[验证记录](verification.md)第 6.4 节。若需回退，恢复本轮前的 shop.scss 并重新构建 Mall。商品中心暂不归档。
