"""Reusable PySide6 presentation widgets for Desktop App V2."""

from __future__ import annotations

from PySide6.QtCore import Qt
from PySide6.QtGui import QImage, QPixmap, QResizeEvent
from PySide6.QtWidgets import (
    QDialog, QDialogButtonBox, QFormLayout, QFrame, QHBoxLayout, QLabel,
    QSizePolicy, QVBoxLayout, QWidget,
)

from dms.desktop.config import DesktopSettings
from dms.desktop.presentation import AlertPresentation, StatePresentation
from dms.desktop.theme import refresh_style


class CameraPreview(QLabel):
    """Aspect-preserving camera viewport with explicit non-video states."""

    def __init__(self) -> None:
        super().__init__()
        self.setObjectName("CameraViewport")
        self.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Expanding)
        self.setMinimumSize(480, 320)
        self._image: QImage | None = None
        self.show_state("CAMERA STANDBY", "Start monitoring to begin")

    def set_image(self, image: QImage) -> None:
        """Keep a detached image and scale it whenever the viewport changes."""
        self._image = image.copy()
        self.setText("")
        self._render_image()

    def show_state(self, title: str, detail: str) -> None:
        """Clear video and show a useful loading, standby, or error state."""
        self._image = None
        self.setPixmap(QPixmap())
        self.setText(f"{title}\n\n{detail}")

    def resizeEvent(self, event: QResizeEvent) -> None:  # noqa: N802 - Qt callback
        super().resizeEvent(event)
        self._render_image()

    def _render_image(self) -> None:
        if self._image is None or self.width() <= 0 or self.height() <= 0:
            return
        pixmap = QPixmap.fromImage(self._image).scaled(
            self.size(),
            Qt.AspectRatioMode.KeepAspectRatio,
            Qt.TransformationMode.SmoothTransformation,
        )
        self.setPixmap(pixmap)


class IndicatorPill(QLabel):
    """Text indicator whose label communicates state in addition to color."""

    def __init__(self, text: str, tone: str = "idle") -> None:
        super().__init__(text)
        self.setObjectName("IndicatorPill")
        self.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.set_tone(tone)

    def set_tone(self, tone: str) -> None:
        self.setProperty("tone", tone)
        refresh_style(self)


class StateCard(QFrame):
    """Prominent, accessible overall driver-state card."""

    def __init__(self) -> None:
        super().__init__()
        self.setObjectName("StateCard")
        self.setProperty("card", True)
        layout = QHBoxLayout(self)
        layout.setContentsMargins(18, 17, 18, 17)
        layout.setSpacing(14)
        self._symbol = QLabel("OK")
        self._symbol.setObjectName("StateSymbol")
        self._symbol.setAlignment(Qt.AlignmentFlag.AlignCenter)
        layout.addWidget(self._symbol, 0, Qt.AlignmentFlag.AlignVCenter)
        text_layout = QVBoxLayout()
        text_layout.setSpacing(2)
        eyebrow = QLabel("DRIVER STATE")
        eyebrow.setProperty("role", "section")
        self._title = QLabel()
        self._title.setObjectName("StateTitle")
        self._summary = QLabel()
        self._summary.setObjectName("StateSummary")
        self._summary.setWordWrap(True)
        text_layout.addWidget(eyebrow)
        text_layout.addWidget(self._title)
        text_layout.addWidget(self._summary)
        layout.addLayout(text_layout, 1)

    def set_presentation(self, presentation: StatePresentation) -> None:
        self.setProperty("tone", presentation.tone)
        self._symbol.setProperty("tone", presentation.tone)
        self._symbol.setText(presentation.symbol)
        self._title.setText(presentation.title)
        self._summary.setText(presentation.summary)
        refresh_style(self)
        refresh_style(self._symbol)


class AlertCard(QFrame):
    """Fixed-footprint alert surface that cannot make the layout jump."""

    def __init__(self) -> None:
        super().__init__()
        self.setObjectName("AlertCard")
        self.setProperty("card", True)
        self.setMinimumHeight(118)
        self.setMaximumHeight(132)
        layout = QVBoxLayout(self)
        layout.setContentsMargins(16, 13, 16, 13)
        layout.setSpacing(4)
        self._badge = QLabel()
        self._badge.setObjectName("AlertBadge")
        self._title = QLabel()
        self._title.setObjectName("AlertTitle")
        self._reason = QLabel()
        self._reason.setObjectName("AlertReason")
        self._reason.setWordWrap(True)
        layout.addWidget(self._badge)
        layout.addWidget(self._title)
        layout.addWidget(self._reason)

    def set_presentation(self, presentation: AlertPresentation) -> None:
        self.setProperty("tone", presentation.tone)
        self._badge.setText(presentation.badge)
        self._title.setText(presentation.title)
        self._reason.setText(presentation.reason)
        refresh_style(self)


class ObservationRow(QFrame):
    """Compact observation with primary value and supporting context."""

    def __init__(self, name: str) -> None:
        super().__init__()
        self.setObjectName("ObservationRow")
        layout = QHBoxLayout(self)
        layout.setContentsMargins(12, 8, 12, 8)
        layout.setSpacing(10)
        label = QLabel(name.upper())
        label.setObjectName("ObservationName")
        label.setFixedWidth(80)
        text_layout = QVBoxLayout()
        text_layout.setSpacing(0)
        self._value = QLabel("—")
        self._value.setObjectName("ObservationValue")
        self._detail = QLabel("Awaiting monitoring data")
        self._detail.setObjectName("ObservationDetail")
        self._detail.setWordWrap(True)
        text_layout.addWidget(self._value)
        text_layout.addWidget(self._detail)
        layout.addWidget(label)
        layout.addLayout(text_layout, 1)

    def set_observation(self, value: str, detail: str) -> None:
        self._value.setText(value)
        self._detail.setText(detail)


class MetricTile(QFrame):
    """Small developer-only metric tile."""

    def __init__(self, name: str) -> None:
        super().__init__()
        self.setObjectName("MetricTile")
        layout = QVBoxLayout(self)
        layout.setContentsMargins(9, 6, 9, 6)
        layout.setSpacing(1)
        label = QLabel(name.upper())
        label.setObjectName("MetricName")
        self._value = QLabel("—")
        self._value.setObjectName("MetricValue")
        self._value.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
        layout.addWidget(label)
        layout.addWidget(self._value)

    def set_value(self, value: str, *, tooltip: str = "") -> None:
        self._value.setText(value)
        self._value.setToolTip(tooltip)


class SettingsDialog(QDialog):
    """Safe V2 settings entry point; advanced thresholds remain config-managed."""

    def __init__(self, settings: DesktopSettings, parent: QWidget | None = None) -> None:
        super().__init__(parent)
        self.setWindowTitle("DMS Settings")
        self.setModal(True)
        self.setMinimumWidth(430)
        layout = QVBoxLayout(self)
        layout.setContentsMargins(22, 20, 22, 18)
        title = QLabel("APPLICATION SETTINGS")
        title.setObjectName("AppTitle")
        subtitle = QLabel(
            "This V2 entry point exposes safe operational information. "
            "Editable preferences will be added after UI validation."
        )
        subtitle.setProperty("role", "muted")
        subtitle.setWordWrap(True)
        layout.addWidget(title)
        layout.addWidget(subtitle)
        form = QFormLayout()
        form.setContentsMargins(0, 12, 0, 12)
        form.setVerticalSpacing(12)
        form.addRow("Camera", QLabel(f"Camera {settings.camera_index}"))
        form.addRow("Alert audio", QLabel("Enabled for configured L2/L3 events"))
        form.addRow("Display", QLabel("Developer telemetry available on demand"))
        form.addRow("Logs", QLabel(str(settings.log_directory)))
        layout.addLayout(form)
        note = QLabel("Safety thresholds remain configuration-managed and are not casual UI controls.")
        note.setProperty("role", "caption")
        note.setWordWrap(True)
        layout.addWidget(note)
        buttons = QDialogButtonBox(QDialogButtonBox.StandardButton.Close)
        buttons.rejected.connect(self.reject)
        layout.addWidget(buttons)
