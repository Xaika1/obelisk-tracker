#pragma once

#include <QList>
#include <QMap>
#include <QString>
#include <QStringList>

namespace Adb {

struct Service {
    QString name;
    QString type;
    QString address;
};

QList<Service> parseMdns(const QString &text);
QMap<QString, QString> parseDevices(const QString &text);
QString pairedGuid(const QString &text);
bool connectedOk(const QString &text);
QString deviceKey(const QString &name);
QString pairingCode(const QString &name, const QString &password);
QStringList qrRows(const QString &text);

}
