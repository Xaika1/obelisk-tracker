import QtQuick
import QtQuick.Controls
import QtQuick.Controls.Material
import QtQuick.Layouts

Dialog {
    id: dialog
    objectName: "pairDialog"
    modal: true
    focus: true
    title: qsTr("Connect a phone")
    padding: 20

    background: Rectangle {
        color: theme.background
        border.color: theme.colors.selection !== undefined ? theme.colors.selection : theme.accent
        radius: theme.radius
    }

    footer: DialogButtonBox {
        background: null
        Button {
            objectName: "pairClose"
            text: qsTr("Close")
            flat: true
            DialogButtonBox.buttonRole: DialogButtonBox.RejectRole
        }
    }

    property var rows: phone ? phone.qr : []

    onOpened: if (phone && !phone.connected) phone.startPairing()
    onClosed: if (phone) phone.cancelPairing()

    Connections {
        target: phone
        function onPaired() { closeTimer.restart() }
    }

    Timer {
        id: closeTimer
        interval: 1500
        onTriggered: if (phone && phone.connected) dialog.close(); else restart()
    }

    RowLayout {
        spacing: 24

        Rectangle {
            Layout.preferredWidth: 248
            Layout.preferredHeight: 248
            Layout.alignment: Qt.AlignTop
            color: "white"
            radius: theme.radius

            Canvas {
                id: qr
                objectName: "qr"
                anchors.fill: parent
                anchors.margins: 12
                visible: dialog.rows.length > 0
                onPaint: {
                    const ctx = getContext("2d")
                    ctx.reset()
                    const n = dialog.rows.length
                    if (!n)
                        return
                    const cell = Math.floor(Math.min(width, height) / n)
                    const off = Math.floor((width - cell * n) / 2)
                    ctx.fillStyle = "black"
                    for (let y = 0; y < n; ++y)
                        for (let x = 0; x < n; ++x)
                            if (dialog.rows[y][x] === "1")
                                ctx.fillRect(off + x * cell, off + y * cell, cell, cell)
                }
                Connections {
                    target: dialog
                    function onRowsChanged() { qr.requestPaint() }
                }
            }

            Label {
                anchors.centerIn: parent
                width: parent.width - 32
                visible: dialog.rows.length === 0
                horizontalAlignment: Text.AlignHCenter
                wrapMode: Text.Wrap
                color: "black"
                text: phone && phone.connected ? qsTr("Phone connected") : ""
            }
        }

        ColumnLayout {
            Layout.preferredWidth: 360
            spacing: 10

            RowLayout {
                spacing: 8
                Rectangle {
                    Layout.preferredWidth: 10
                    Layout.preferredHeight: 10
                    radius: 5
                    color: phone && phone.connected ? "#4caf50" : theme.accent
                }
                Label {
                    objectName: "pairStatus"
                    Layout.fillWidth: true
                    wrapMode: Text.Wrap
                    text: phone ? phone.text : ""
                }
            }

            Repeater {
                model: [
                    qsTr("On the phone: Settings → Developer options → Wireless debugging (turn on)"),
                    qsTr("Tap “Pair device with QR code”"),
                    qsTr("Point the camera at the code on the left"),
                    qsTr("Done: the phone is remembered and connects by itself next time")
                ]
                delegate: RowLayout {
                    required property string modelData
                    required property int index
                    spacing: 10
                    Label {
                        text: index + 1
                        color: theme.accent
                        font.bold: true
                        Layout.alignment: Qt.AlignTop
                    }
                    Label {
                        Layout.preferredWidth: 330
                        wrapMode: Text.Wrap
                        text: modelData
                    }
                }
            }

            Label {
                Layout.preferredWidth: 360
                wrapMode: Text.Wrap
                opacity: 0.7
                text: qsTr("Android 11+, phone and computer on the same Wi-Fi. Connect to someone else's phone only with the owner's consent.")
            }

            Button {
                objectName: "forgetPhone"
                visible: phone && phone.device !== ""
                text: qsTr("Forget this phone")
                flat: true
                Material.roundedScale: theme.radius
                onClicked: { phone.forget(); phone.startPairing() }
            }
        }
    }
}
