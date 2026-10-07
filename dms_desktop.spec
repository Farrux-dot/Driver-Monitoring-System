# PyInstaller one-folder build for the Windows DMS desktop application.

from pathlib import Path

import PySide6
from PyInstaller.utils.hooks import collect_all


mediapipe_datas, mediapipe_binaries, mediapipe_hiddenimports = collect_all("mediapipe")
pyside_directory = Path(PySide6.__file__).parent
pyside_runtime_binaries = [
    (str(pyside_directory / name), ".")
    for name in (
        "MSVCP140.dll",
        "MSVCP140_1.dll",
        "MSVCP140_2.dll",
        "VCRUNTIME140.dll",
        "VCRUNTIME140_1.dll",
    )
]

analysis = Analysis(
    ["src/dms/desktop/qt_app.py"],
    pathex=["src"],
    binaries=pyside_runtime_binaries + mediapipe_binaries,
    datas=(
        mediapipe_datas
        + [
            ("configs/desktop_app.json", "configs"),
            ("models/face_landmarker.task", "models"),
        ]
    ),
    hiddenimports=mediapipe_hiddenimports,
    hookspath=[],
    hooksconfig={},
    runtime_hooks=[],
    excludes=[],
    noarchive=False,
    optimize=0,
)

# The Codex host exposes Poppler ICU DLLs on PATH. They are ABI-incompatible
# with Qt and must not shadow Windows' compatible system ICU forwarder.
analysis.binaries = [
    entry
    for entry in analysis.binaries
    if Path(entry[0]).name.lower() not in {"icuuc.dll", "icudt78.dll"}
]

pyz = PYZ(analysis.pure)

executable = EXE(
    pyz,
    analysis.scripts,
    [],
    exclude_binaries=True,
    name="DriverMonitoringSystem",
    debug=False,
    bootloader_ignore_signals=False,
    strip=False,
    upx=True,
    console=False,
    disable_windowed_traceback=False,
)

collection = COLLECT(
    executable,
    analysis.binaries,
    analysis.datas,
    strip=False,
    upx=True,
    upx_exclude=[],
    name="DriverMonitoringSystem",
)
