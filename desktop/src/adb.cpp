#include "adb.h"

#include <QRegularExpression>

#include <qrencode.h>

namespace Adb {

QList<Service> parseMdns(const QString &text) {
    QList<Service> out;
    for (const QString &line : text.split('\n')) {
        const QStringList parts = line.trimmed().split('\t');
        if (parts.size() < 3 || !parts[1].startsWith("_adb"))
            continue;
        out << Service{parts[0].trimmed(), parts[1].trimmed().section('.', 0, 0), parts[2].trimmed()};
    }
    return out;
}

QMap<QString, QString> parseDevices(const QString &text) {
    QMap<QString, QString> out;
    for (const QString &line : text.split('\n')) {
        const QStringList parts = line.trimmed().split('\t');
        if (parts.size() == 2 && !parts[0].isEmpty())
            out.insert(parts[0], parts[1].trimmed());
    }
    return out;
}

QString pairedGuid(const QString &text) {
    static const QRegularExpression ok("Successfully paired to \\S+ \\[guid=([^\\]]+)\\]");
    return ok.match(text).captured(1);
}

bool connectedOk(const QString &text) {
    return text.contains("connected to ") && !text.contains("failed") && !text.contains("cannot");
}

QString deviceKey(const QString &name) {
    QString base = name.section(' ', 0, 0).section('.', 0, 0);
    static const QRegularExpression suffix("^(adb-[^-]+)-[^-]+$");
    const auto m = suffix.match(base);
    return m.hasMatch() ? m.captured(1) : base;
}

QString pairingCode(const QString &name, const QString &password) {
    return QStringLiteral("WIFI:T:ADB;S:%1;P:%2;;").arg(name, password);
}

QStringList qrRows(const QString &text) {
    QStringList rows;
    const QByteArray utf8 = text.toUtf8();
    QRcode *code = QRcode_encodeString(utf8.constData(), 0, QR_ECLEVEL_M, QR_MODE_8, 1);
    if (!code)
        return rows;
    for (int y = 0; y < code->width; ++y) {
        QString row(code->width, '0');
        for (int x = 0; x < code->width; ++x)
            if (code->data[y * code->width + x] & 1)
                row[x] = '1';
        rows << row;
    }
    QRcode_free(code);
    return rows;
}

}
