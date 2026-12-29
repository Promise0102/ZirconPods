# RosePods 0.17.1 产品图与配色

应用按 [型号与图片映射表](../../app/src/main/java/local/roselink/lite/ProductCatalog.java) 从本地选择素材。下表列出的配色仅对应可用的官方图片，不能代表每一款的所有零售配色。首次使用默认展示第一项，部分蓝牙名称明确带有颜色的 Ceramics X、Explorer 设备按名称选择。可在首页或设备设置里更改。

## 图片来源

依据 RoseLink 3.8.1 的设备图资源命名和配色清单，提取了品牌公开提供的图片。另从[弱水时砂中国官网](https://www.roseselsa.com/)和[国际官网](https://global.roseselsa.com/)选取同型号商品图。2026-12-29 核对合计 181 个不同文件，其中 RoseLink 168 个、中国官网 11 个、国际官网 2 个。原图文件未重绘、改色或重新编码。界面显示时等比缩放。

图片、外观、商标和相关角色归各自权利人所有。项目的 GPL-3.0 仅用于代码。未取得单独的图片再分发授权，公开分发前请确认素材使用许可。[来源记录](sources.tsv) 包含来源、原型号或配色、去除临时参数的路径和 SHA-256。部分 CDN 路径具有时效性。应用不依赖这些地址联网加载。

## 覆盖范围

46 份配置中 43 份有图，35 份提供多色选择。Ceramics MK2 5736、Ceramics Ultra HSC 2710、Ceramics X 7034、SportFeel 8912F 等同外观配置复用系列图片。MK2 8912F 保留相应版本的独立配色素材。没有可信图的设备仅显示型号及 RP 标识。图片覆盖和协议支持相互独立，硬件功能见 [设备兼容性](../../设备兼容性.md)。

| 型号或版本 | 可选配色或单张主图 |
| --- | --- |
| ROSE Zircon | 夜黑、云灰、樱紫 |
| EarFeel i7 | 耀黑、银色、凝紫 |
| EarFeel i5 | 武士灰、香槟金、远天蓝 |
| EarFree i3 | 黑色、白色、香槟色 |
| Ceramics Ultra | 墨云黑、浅云白、星云灰 |
| Ceramics Ultra · HSC 2710 | 墨云黑、浅云白、星云灰 |
| Ceramics MK2 | 松墨黑、云峰白、暮山紫 |
| Ceramics MK2 · 5736 | 松墨黑、云峰白、暮山紫 |
| Ceramics MK2 · 8912F | 松墨黑、云峰白、暮山紫 |
| Ceramics X | 暗夜黑、星空灰、珍珠白、薄荷绿 |
| Ceramics X · 7034 | 暗夜黑、星空灰、珍珠白、薄荷绿 |
| Ceramics | 武士灰、恺士白、象牙白 |
| Astro X | 墨黑、银灰、水蓝 |
| OpenFeel | 夜幕黑、月影白、春芽绿 |
| OpenFeel L | 暂无对应官方图 |
| OpenFeel MK2 | 檀黑、缎银、琉蓝 |
| SportFree | 雾灰、藏蓝、兰紫 |
| SportFeel · 8912F | 雾灰、藏蓝、兰紫 |
| BudsFree i | 武士灰、香槟色、粉色、象牙白 |
| BudsFeel MK2 | 雾夜黑、流雪银、冰川蓝 |
| HeadFree | 曜黑、流银 |
| SpeakFree | 耀石灰、霜月白、静谧紫 |
| SpeakFeel 2 | 霜月白 |
| OpenFun | 黑巫师、百灵兽、蓝皮仔 |
| OpenLink | 香槟色 |
| Swift | 黑色、儿童款活力橙、儿童款糖果紫 |
| Swift 2 | 沙砾灰、柔兰紫 |
| Cambrian | 砂石黑、轻纱灰、晴山蓝 |
| Agate | 玛瑙黑、玛瑙白、玛瑙金 |
| Agate X | 黑色、白色、金色 |
| Explorer | 黑色、粉色 |
| Moka | 黑色、银色 |
| AuraMic | 黑色 |
| First Angel | 黑红、银白、黑金 |
| Coral | 黑色、米色、蓝色、绿色 |
| KY01 | 暂无对应官方图 |
| Mirror | 深岩黑、薄暮白、海沫蓝 |
| Opal | 云烟灰、梦幻蓝 |
| Jasmine | 霁灰、雾蓝、暮紫 |
| Hyacinth | 曜黑、米白、兰紫 |
| Furina | 蓝色 |
| Magician | 暂无对应官方图 |
| Luminous Agumon | 橙色 |
| Luminous Gabumon | 蓝色 |
| Luminous Tailmon | 粉色 |
| Luminous Patamon | 黄色 |

## 验证方式

运行 android/test.ps1 核对每个型号、配色、左右耳资源与文件关联。运行 android/tests/device-store/test.ps1 核对同名设备和型号校正后的配色保存。系统实时更新的图片显示仍受 Android 与厂商系统版本和授权影响。
