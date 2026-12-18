#include "backend.h"

#include <QCoreApplication>
#include <QJsonDocument>
#include <QJsonObject>

Backend::Backend(const QString &webRoot, QObject *parent) : QObject(parent), m_webRoot(webRoot) {}

QString Backend::phoneText() const {
    return m_connected ? tr("Phone connected") : tr("Phone not connected");
}

bool Backend::bridgeMessage(const QString &message) {
    static const QString prefix = QStringLiteral("OTBRIDGE ");
    if (!message.startsWith(prefix))
        return false;
    const QJsonObject object = QJsonDocument::fromJson(message.mid(prefix.size()).toUtf8()).object();
    const QString name = object.value("name").toString();
    if (name == "lang")
        emit languageRequested(object.value("value").toString());
    else if (name == "exportStats")
        exportStats();
    else if (name == "scanCards")
        scanCards();
    else
        return false;
    return true;
}

QString Backend::stateScript() const {
    const QJsonObject status{{"enabled", m_connected}, {"running", false}};
    return QStringLiteral("(function(s){if(!s)return;s.status=%1;s.version=%2;})(window.__ot);")
        .arg(QString::fromUtf8(QJsonDocument(status).toJson(QJsonDocument::Compact)),
             QString::fromUtf8(QJsonDocument(QJsonObject{{"v", QCoreApplication::applicationVersion()}}).toJson(QJsonDocument::Compact)) + ".v");
}

void Backend::exportStats() {
    if (!m_connected)
        emit notice(tr("Connect the phone first"));
}

void Backend::scanCards() {
    if (!m_connected)
        emit notice(tr("Connect the phone first"));
}
