#include "backend.h"

#include <QCoreApplication>
#include <QJsonDocument>
#include <QJsonObject>

#include "phone.h"

Backend::Backend(const QString &webRoot, Phone *phone, QObject *parent) : QObject(parent), m_webRoot(webRoot), m_phone(phone) {
    if (m_phone)
        connect(m_phone, &Phone::changed, this, &Backend::phoneChanged);
}

bool Backend::connected() const {
    return m_phone && m_phone->connected();
}

QString Backend::serial() const {
    return m_phone ? m_phone->serial() : QString();
}

QString Backend::phoneText() const {
    return m_phone ? m_phone->text() : tr("Phone not connected");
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
    const QJsonObject status{{"enabled", connected()}, {"running", false}};
    return QStringLiteral("(function(s){if(!s)return;s.status=%1;s.version=%2;})(window.__ot);")
        .arg(QString::fromUtf8(QJsonDocument(status).toJson(QJsonDocument::Compact)),
             QString::fromUtf8(QJsonDocument(QJsonObject{{"v", QCoreApplication::applicationVersion()}}).toJson(QJsonDocument::Compact)) + ".v");
}

void Backend::exportStats() {
    if (!connected())
        emit notice(tr("Connect the phone first"));
}

void Backend::scanCards() {
    if (!connected())
        emit notice(tr("Connect the phone first"));
}
