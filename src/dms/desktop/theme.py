"""Automotive-inspired Qt theme for Desktop App V2."""

from __future__ import annotations


APP_STYLE = """
QMainWindow, QWidget#AppRoot {
    background-color: #080D14;
    color: #EAF0F8;
    font-family: "Segoe UI";
    font-size: 14px;
}
QWidget {
    color: #EAF0F8;
    font-family: "Segoe UI";
}
QFrame[card="true"] {
    background-color: #111925;
    border: 1px solid #243246;
    border-radius: 16px;
}
QFrame#TopBar {
    background: transparent;
    border: none;
}
QLabel#BrandMark {
    background-color: #16B8CB;
    color: #051116;
    border-radius: 10px;
    font-size: 15px;
    font-weight: 800;
    padding: 8px 10px;
}
QLabel#AppTitle {
    color: #F7FAFD;
    font-size: 22px;
    font-weight: 700;
}
QLabel#AppSubtitle, QLabel[role="muted"] {
    color: #8493A8;
}
QLabel[role="section"] {
    color: #A8B5C6;
    font-size: 11px;
    font-weight: 700;
}
QLabel[role="caption"] {
    color: #78889F;
    font-size: 12px;
}
QPushButton {
    min-height: 38px;
    padding: 0 15px;
    border: 1px solid #304159;
    border-radius: 10px;
    background-color: #162131;
    color: #DDE6F2;
    font-weight: 600;
}
QPushButton:hover {
    border-color: #4B617D;
    background-color: #1B2A3D;
}
QPushButton:pressed {
    background-color: #101A28;
}
QPushButton:disabled {
    color: #5F6B7A;
    background-color: #111925;
    border-color: #202C3D;
}
QPushButton#PrimaryButton {
    min-height: 46px;
    background-color: #16B8CB;
    border: 1px solid #35D3E3;
    color: #041115;
    font-weight: 800;
}
QPushButton#PrimaryButton:hover {
    background-color: #2AC8DA;
}
QPushButton#StopButton {
    min-height: 46px;
    background-color: transparent;
    border-color: #53627A;
}
QPushButton#StopButton:enabled:hover {
    color: #FFD9D9;
    border-color: #FF6B6B;
    background-color: #2B171D;
}
QPushButton#DeveloperButton:checked {
    color: #77E4EF;
    border-color: #16B8CB;
    background-color: #102A32;
}
QLineEdit {
    min-height: 40px;
    padding: 0 12px;
    color: #F2F6FB;
    background-color: #0B121C;
    border: 1px solid #2A394E;
    border-radius: 9px;
    selection-background-color: #16B8CB;
}
QLineEdit:focus {
    border: 1px solid #16B8CB;
}
QLineEdit:disabled {
    color: #718096;
    background-color: #0D141E;
}
QLabel#CameraViewport {
    background-color: #05080D;
    color: #7E8DA1;
    border: 1px solid #202C3C;
    border-radius: 12px;
    font-size: 16px;
    font-weight: 600;
}
QLabel#DurationValue {
    color: #F6F9FC;
    font-size: 21px;
    font-weight: 700;
}
QFrame#StateCard[tone="normal"] { background-color: #0E2926; border-color: #1C6A60; }
QFrame#StateCard[tone="elevated"] { background-color: #2A2514; border-color: #76611F; }
QFrame#StateCard[tone="warning"] { background-color: #302014; border-color: #955A20; }
QFrame#StateCard[tone="critical"] { background-color: #32151A; border-color: #A83543; }
QLabel#StateSymbol {
    min-width: 56px;
    min-height: 56px;
    border-radius: 28px;
    font-size: 18px;
    font-weight: 900;
    qproperty-alignment: AlignCenter;
}
QLabel#StateSymbol[tone="normal"] { background-color: #1AC5A4; color: #04241D; }
QLabel#StateSymbol[tone="elevated"] { background-color: #E0B84A; color: #261E05; }
QLabel#StateSymbol[tone="warning"] { background-color: #FF9F43; color: #291401; }
QLabel#StateSymbol[tone="critical"] { background-color: #FF5968; color: #2A0307; }
QLabel#StateTitle {
    color: #FFFFFF;
    font-size: 27px;
    font-weight: 800;
}
QLabel#StateSummary { color: #C1CDDA; font-size: 13px; }
QFrame#AlertCard[tone="idle"] { background-color: #0E1621; border-color: #26364B; }
QFrame#AlertCard[tone="cleared"] { background-color: #14202B; border-color: #3F5870; }
QFrame#AlertCard[tone="warning"] { background-color: #2C2012; border-color: #C47826; }
QFrame#AlertCard[tone="critical"] { background-color: #351419; border-color: #F04E5E; }
QLabel#AlertBadge {
    color: #91A2B8;
    font-size: 11px;
    font-weight: 800;
}
QLabel#AlertTitle { color: #FFFFFF; font-size: 16px; font-weight: 800; }
QLabel#AlertReason { color: #B5C1D0; font-size: 12px; }
QFrame#ObservationRow {
    background-color: #0C141F;
    border: 1px solid #1E2B3D;
    border-radius: 10px;
}
QLabel#ObservationName { color: #8D9BB0; font-size: 12px; }
QLabel#ObservationValue { color: #F0F4F9; font-size: 14px; font-weight: 700; }
QLabel#ObservationDetail { color: #697A91; font-size: 11px; }
QLabel#IndicatorPill {
    border-radius: 9px;
    padding: 3px 8px;
    font-size: 10px;
    font-weight: 800;
}
QLabel#IndicatorPill[tone="active"] { color: #71E8D0; background-color: #11352F; border: 1px solid #206F62; }
QLabel#IndicatorPill[tone="idle"] { color: #8D9BB0; background-color: #131D2A; border: 1px solid #2A394D; }
QLabel#IndicatorPill[tone="warning"] { color: #FFD089; background-color: #392712; border: 1px solid #81521E; }
QLabel#IndicatorPill[tone="critical"] { color: #FFB1B8; background-color: #3A171D; border: 1px solid #8B2E39; }
QFrame#DeveloperPanel {
    background-color: #0D151F;
    border: 1px solid #27364A;
    border-radius: 14px;
}
QFrame#MetricTile {
    background-color: #111C29;
    border: 1px solid #202F42;
    border-radius: 8px;
}
QLabel#MetricName { color: #718299; font-size: 10px; font-weight: 700; }
QLabel#MetricValue { color: #DFE7F1; font-size: 12px; font-weight: 600; }
QScrollArea { background: transparent; border: none; }
QScrollArea#StatusScroll, QScrollArea#StatusScroll QWidget#qt_scrollarea_viewport,
QWidget#StatusContent { background-color: #080D14; }
QScrollBar:vertical {
    background: #0B111A;
    width: 8px;
    margin: 2px;
}
QScrollBar::handle:vertical { background: #314158; border-radius: 4px; min-height: 30px; }
QScrollBar::add-line:vertical, QScrollBar::sub-line:vertical { height: 0; }
QSplitter::handle { background-color: #080D14; width: 8px; }
QDialog { background-color: #0B111A; color: #EAF0F8; }
QMessageBox { background-color: #111925; }
QToolTip {
    color: #F1F5FA;
    background-color: #182334;
    border: 1px solid #3A4B63;
    padding: 6px;
}
"""


def refresh_style(widget: object) -> None:
    """Re-evaluate Qt selectors after a dynamic property changes."""
    style = widget.style()
    style.unpolish(widget)
    style.polish(widget)
    widget.update()
