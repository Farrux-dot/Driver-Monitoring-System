# Windows executable build

Desktop App V1 is packaged with PyInstaller in one-folder mode. This produces
`dist/DriverMonitoringSystem/DriverMonitoringSystem.exe` plus the runtime
libraries required by PySide6, MediaPipe, and OpenCV.

One-folder mode is intentional for the first executable milestone: it starts
faster and is easier to diagnose than extracting a large single-file bundle on
every launch. The entire `DriverMonitoringSystem` folder must stay together.

## Build

From the repository root:

```powershell
.\.venv\Scripts\python.exe -m PyInstaller --noconfirm --clean dms_desktop.spec
```

## Run

Double-click:

```text
dist\DriverMonitoringSystem\DriverMonitoringSystem.exe
```

The bundled configuration and face-landmark model are read from the application
package. Session logs are created in a writable `logs` folder beside the
executable. The executable is not a certified automotive product and is not
code-signed or distributed through an installer yet.
