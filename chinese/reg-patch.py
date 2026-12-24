#!/usr/bin/env python3
"""向 Wine 前缀的 system.reg 注入中文字体注册与字体替换项（zh-CN 本地化）。

用法: reg-patch.py <system.reg 路径> [更多 system.reg 路径...]

做两件事：
 1. 在 ...\\CurrentVersion\\Fonts 段注册随包注入的 Noto Sans CJK SC
 2. 在 ...\\CurrentVersion\\FontSubstitutes 段把 SimSun / 微软雅黑 / SimHei / KaiTi /
    FangSong / MS Shell Dlg 等替换为 "Noto Sans CJK SC"
    （上游模板里 "MS Shell Dlg" 指向 SimSun，但没有 SimSun→Noto 的替换，中文界面会显示方块）

Wine 的注册表是文本格式，段头形如 `[Software\\Microsoft\\...\\Fonts] 1758569987`
（后面可能带时间戳），段内可能还有 `#time=...` 等元数据行，所以按"整段切分 + 行列表"处理，
不用原始偏移，避免错位损坏。幂等：重复运行不会改动已存在的条目。
"""
import re
import sys

FONTS = [
    ("Noto Sans CJK SC (TrueType)", "NotoSansCJKsc-Regular.otf"),
    ("Noto Sans CJK SC Bold (TrueType)", "NotoSansCJKsc-Bold.otf"),
]

SUBSTITUTES = [
    ("SimSun", "Noto Sans CJK SC"),
    ("NSimSun", "Noto Sans CJK SC"),
    ("SimHei", "Noto Sans CJK SC"),
    ("Microsoft YaHei", "Noto Sans CJK SC"),
    ("Microsoft YaHei UI", "Noto Sans CJK SC"),
    ("KaiTi", "Noto Sans CJK SC"),
    ("FangSong", "Noto Sans CJK SC"),
    ("Microsoft JhengHei", "Noto Sans CJK SC"),
    ("Microsoft JhengHei UI", "Noto Sans CJK SC"),
    ("MingLiU", "Noto Sans CJK SC"),
    ("PMingLiU", "Noto Sans CJK SC"),
    ("MS Shell Dlg", "Noto Sans CJK SC"),
    ("MS Shell Dlg 2", "Noto Sans CJK SC"),
    ("Tahoma", "Noto Sans CJK SC"),
    ("Segoe UI", "Noto Sans CJK SC"),
]

HEADER_RE = re.compile(r"^\[(?P<name>[^\]]+)\](?:[ \t]+\d+)?[ \t]*\r?\n?$")


def upsert(body, name, value):
    """在段内设 "name"="value"；返回 (行列表, 描述或 None)。"""
    wanted = f'"{name}"="{value}"'
    pat = re.compile(r'^"%s"=' % re.escape(name))
    eol = "\r\n" if body and body[0].endswith("\r\n") else "\n"
    for i in range(1, len(body)):
        line = body[i]
        if pat.match(line):
            if line.rstrip("\r\n") == wanted:
                return body, None
            return body[:i] + [wanted + eol] + body[i + 1:], f"~= {name}"
    at = 1
    while at < len(body) and (body[at].startswith("#") or body[at].lstrip().startswith((";", "["))):
        at += 1
    return body[:at] + [wanted + eol] + body[at:], f"+= {name}"


def patch(path):
    with open(path, "r", encoding="utf-8", errors="surrogateescape", newline="") as fh:
        lines = fh.read().splitlines(keepends=True)

    sections = []  # [(name|None, [lines])]
    for line in lines:
        m = HEADER_RE.match(line)
        if m:
            sections.append([m.group("name"), [line]])
        elif sections:
            sections[-1][1].append(line)
        else:
            sections.append([None, [line]])

    changed = []
    for sec in sections:
        name, body = sec
        if not name:
            continue
        if name.endswith("CurrentVersion\\\\Fonts"):
            for fname, ffile in FONTS:
                body, c = upsert(body, fname, ffile)
                if c:
                    changed.append(f"Fonts {c}")
        elif name.endswith("CurrentVersion\\\\FontSubstitutes"):
            for sname, target in SUBSTITUTES:
                body, c = upsert(body, sname, target)
                if c:
                    changed.append(f"Substitutes {c}")
        sec[1] = body

    if changed:
        out = "".join(line for _, body in sections for line in body)
        with open(path, "w", encoding="utf-8", errors="surrogateescape", newline="") as fh:
            fh.write(out)
    print(f"  {path}: {len(changed)} changes" + (f" ({'; '.join(changed[:4])}…)" if changed else ""))
    return changed


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        return 1
    for p in sys.argv[1:]:
        patch(p)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
