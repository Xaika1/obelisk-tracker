import QtQuick
import QtWebEngine

Item {
    id: area

    function reload() {
        if (view.item)
            view.item.reload()
    }

    Connections {
        target: webProfiles
        function onCurrentChanged() { view.active = false; view.active = true }
    }

    Loader {
        id: view
        anchors.fill: parent
        sourceComponent: WebEngineView {
            id: web
            profile: webProfiles.current
            settings.javascriptCanAccessClipboard: true
            settings.javascriptCanPaste: true
            settings.localStorageEnabled: true

            Component.onCompleted: {
                const s = WebEngine.script()
                s.name = "otbridge"
                s.sourceUrl = "qrc:/bridge.js"
                s.injectionPoint = WebEngineScript.DocumentCreation
                s.worldId = WebEngineScript.MainWorld
                userScripts.insert(s)
                url = backend.webUrl
            }

            onLoadingChanged: function(info) {
                if (info.status === WebEngineView.LoadSucceededStatus)
                    web.runJavaScript(backend.stateScript())
                else if (info.status === WebEngineView.LoadFailedStatus)
                    console.warn("web: " + info.url + " " + info.errorString)
            }
            onJavaScriptConsoleMessage: function(level, message, line, source) {
                if (!backend.bridgeMessage(message) && level === WebEngineView.ErrorMessageLevel)
                    console.warn("web: " + source + ":" + line + " " + message)
            }
            onPermissionRequested: function(permission) {
                if (permission.permissionType === WebEnginePermission.PermissionType.ClipboardReadWrite)
                    permission.grant()
                else
                    permission.deny()
            }

            Connections {
                target: backend
                function onScript(js) { web.runJavaScript(js) }
                function onPhoneChanged() { web.runJavaScript(backend.stateScript()) }
            }
        }
    }
}
