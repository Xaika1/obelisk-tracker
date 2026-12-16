#pragma once

#include <QByteArray>
#include <QString>

namespace WebRoot {
QString find(const QString &appDir);
QString resolve(const QString &root, const QString &urlPath);
QByteArray mime(const QString &path);
}
