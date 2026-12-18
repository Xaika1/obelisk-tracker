import QtQuick
import QtQuick.Controls
import QtQuick.Controls.Material
import QtQuick.Layouts

ApplicationWindow {
    id: win
    width: 1180
    height: 820
    minimumWidth: 720
    minimumHeight: 520
    visible: true
    title: "Obelisk Tracker"
    color: theme.background

    Material.theme: theme.light ? Material.Light : Material.Dark
    Material.accent: theme.accent
    Material.background: theme.background
    Material.foreground: theme.foreground

    readonly property bool rightToLeft: Qt.application.layoutDirection === Qt.RightToLeft
    property string noticeText: ""

    Shortcut { sequences: ["F1", "Ctrl+?"]; onActivated: help.opened ? help.close() : help.open() }
    Shortcut { sequence: "Ctrl+Q"; onActivated: Qt.quit() }
    Shortcut { sequence: "Ctrl+W"; onActivated: win.close() }
    Shortcut { sequence: "Ctrl+R"; onActivated: webArea.reload() }
    Shortcut { sequence: "Ctrl+E"; onActivated: backend.exportStats() }
    Shortcut { sequence: "Ctrl+K"; onActivated: backend.scanCards() }
    Shortcut { sequence: "Ctrl+N"; onActivated: addProfile.open() }
    Shortcut { sequence: "Ctrl+L"; onActivated: pair.open() }

    Connections {
        target: backend
        function onNotice(text) { win.noticeText = text; noticeTimer.restart() }
    }

    Timer { id: noticeTimer; interval: 5000; onTriggered: win.noticeText = "" }

    ColumnLayout {
        anchors.fill: parent
        spacing: 0
        LayoutMirroring.enabled: win.rightToLeft
        LayoutMirroring.childrenInherit: true

        Rectangle {
            Layout.fillWidth: true
            Layout.preferredHeight: bar.implicitHeight + 16
            color: Qt.darker(theme.background, theme.light ? 1.04 : 1.25)

            RowLayout {
                id: bar
                anchors.fill: parent
                anchors.leftMargin: 12
                anchors.rightMargin: 12
                spacing: 6

                ComboBox {
                    id: profileBox
                    objectName: "profileBox"
                    Layout.fillWidth: true
                    Layout.minimumWidth: 90
                    Layout.maximumWidth: 220
                    Material.roundedScale: theme.radius
                    model: profiles.list
                    textRole: "name"
                    valueRole: "id"
                    currentIndex: profiles.currentIndex
                    onActivated: profiles.select(currentValue)
                    ToolTip.visible: hovered
                    ToolTip.text: qsTr("Profile: each has its own data")
                }

                Button {
                    objectName: "addProfile"
                    text: "+"
                    flat: true
                    Material.roundedScale: theme.radius
                    onClicked: addProfile.open()
                    ToolTip.visible: hovered
                    ToolTip.text: qsTr("New profile (Ctrl+N)")
                }

                Rectangle {
                    Layout.preferredWidth: 10
                    Layout.preferredHeight: 10
                    radius: 5
                    color: backend.connected ? "#4caf50" : theme.colors.red !== undefined ? theme.colors.red : "#e53935"
                }

                Label {
                    objectName: "phone"
                    text: backend.phoneText
                    elide: Text.ElideRight
                    Layout.fillWidth: true
                    Layout.minimumWidth: Math.min(implicitWidth, 160)

                    MouseArea {
                        anchors.fill: parent
                        cursorShape: Qt.PointingHandCursor
                        onClicked: pair.open()
                    }
                }

                Button {
                    objectName: "connectButton"
                    visible: !backend.connected
                    text: qsTr("Connect")
                    flat: true
                    Material.roundedScale: theme.radius
                    onClicked: pair.open()
                    ToolTip.visible: hovered
                    ToolTip.text: qsTr("Connect a phone") + " (Ctrl+L)"
                }

                Label {
                    objectName: "notice"
                    visible: win.noticeText !== ""
                    text: win.noticeText
                    color: theme.accent
                    elide: Text.ElideRight
                    Layout.maximumWidth: 320
                }

                Button {
                    objectName: "exportButton"
                    text: qsTr("Update")
                    enabled: backend.connected && !backend.busy
                    Material.roundedScale: theme.radius
                    onClicked: backend.exportStats()
                    ToolTip.visible: hovered
                    ToolTip.text: qsTr("Export stats from the phone") + " (Ctrl+E)"
                }
            }
        }

        Loader {
            id: webArea
            objectName: "webArea"
            Layout.fillWidth: true
            Layout.fillHeight: true
            active: webEnabled
            source: "qrc:/WebArea.qml"

            function reload() {
                if (item)
                    item.reload()
            }
        }

        Label {
            objectName: "noWeb"
            visible: !webEnabled
            Layout.fillWidth: true
            Layout.fillHeight: true
            horizontalAlignment: Text.AlignHCenter
            verticalAlignment: Text.AlignVCenter
            wrapMode: Text.Wrap
            text: qsTr("The tracker's web interface was not found. Reinstall Obelisk Tracker.")
        }
    }

    Dialog {
        id: addProfile
        objectName: "addProfileDialog"
        anchors.centerIn: Overlay.overlay
        modal: true
        focus: true
        title: qsTr("New profile")
        standardButtons: Dialog.Ok | Dialog.Cancel
        onOpened: { nameField.text = ""; nameField.forceActiveFocus() }
        onAccepted: profiles.add(nameField.text)

        TextField {
            id: nameField
            objectName: "profileName"
            width: 300
            placeholderText: qsTr("Player or phone name")
            Material.roundedScale: theme.radius
            onAccepted: addProfile.accept()
        }
    }

    PairDialog {
        id: pair
        anchors.centerIn: Overlay.overlay
    }

    Popup {
        id: help
        objectName: "help"
        anchors.centerIn: Overlay.overlay
        modal: true
        focus: true
        padding: 24
        background: Rectangle {
            color: theme.background
            border.color: theme.colors.selection
            radius: theme.radius
        }

        ColumnLayout {
            spacing: 8
            LayoutMirroring.enabled: win.rightToLeft
            LayoutMirroring.childrenInherit: true

            Repeater {
                model: [
                    { keys: "Ctrl+E", action: qsTr("Export stats from the phone") },
                    { keys: "Ctrl+K", action: qsTr("Detect cards on the phone") },
                    { keys: "Ctrl+L", action: qsTr("Connect a phone") },
                    { keys: "Ctrl+N", action: qsTr("New profile") },
                    { keys: "Ctrl+R", action: qsTr("Reload the interface") },
                    { keys: "F1", action: qsTr("Show or hide the shortcuts") },
                    { keys: "Ctrl+Q", action: qsTr("Quit") }
                ]
                delegate: RowLayout {
                    required property var modelData
                    spacing: 24

                    Label {
                        Layout.preferredWidth: 72
                        text: modelData.keys
                        color: theme.accent
                        font.bold: true
                    }
                    Label { text: modelData.action }
                }
            }
        }
    }
}
