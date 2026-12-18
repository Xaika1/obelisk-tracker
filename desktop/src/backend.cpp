#include "backend.h"

#include <QCoreApplication>
#include <QJsonDocument>
#include <QJsonArray>
#include <QJsonObject>

#include "jobs.h"
#include "phone.h"

Backend::Backend(const QString &webRoot, Phone *phone, QObject *parent)
    : QObject(parent), m_webRoot(webRoot), m_phone(phone), m_jobs(new Jobs(phone ? phone->adb() : QStringLiteral("adb"), this)) {
    if (m_phone)
        connect(m_phone, &Phone::changed, this, &Backend::phoneChanged);
    connect(m_jobs, &Jobs::runningChanged, this, &Backend::phoneChanged);
    connect(m_jobs, &Jobs::failed, this, [this](const QString &message) { emit notice(message); });
    connect(m_jobs, &Jobs::exportReady, this, [this](const QString &text) {
        deliver("pending", text, "checkPending");
        emit notice(tr("Export received from the phone"));
    });
    connect(m_jobs, &Jobs::cardsReady, this, [this](const QString &text) {
        deliver("cards", text, "checkCards");
        emit notice(tr("Cards read: check them on the Cards screen"));
    });
}

bool Backend::busy() const {
    return m_jobs->running();
}

void Backend::deliver(const QString &field, const QString &text, const QString &check) {
    const QString value = QString::fromUtf8(QJsonDocument(QJsonArray{text}).toJson(QJsonDocument::Compact));
    emit script(QStringLiteral("(function(s,t){if(!s)return;s.%1=t;if(window.OT&&window.OT.%2)window.OT.%2();})(window.__ot,%3[0]);")
                    .arg(field, check, value));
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
    const QJsonObject status{{"enabled", connected()}, {"running", busy()}};
    return QStringLiteral("(function(s){if(!s)return;s.status=%1;s.version=%2;})(window.__ot);")
        .arg(QString::fromUtf8(QJsonDocument(status).toJson(QJsonDocument::Compact)),
             QString::fromUtf8(QJsonDocument(QJsonObject{{"v", QCoreApplication::applicationVersion()}}).toJson(QJsonDocument::Compact)) + ".v");
}

void Backend::exportStats() {
    if (!connected())
        emit notice(tr("Connect the phone first"));
    else if (!m_jobs->start("export", serial()))
        emit notice(tr("The phone is busy with the previous command"));
    else
        emit notice(tr("The bot enters EXPORTSTATS on the phone…"));
}

void Backend::scanCards() {
    if (!connected())
        emit notice(tr("Connect the phone first"));
    else if (!m_jobs->start("cards", serial()))
        emit notice(tr("The phone is busy with the previous command"));
    else
        emit notice(tr("The bot reads the cards on the phone, about a minute…"));
}
