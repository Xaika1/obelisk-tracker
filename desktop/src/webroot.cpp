#include "webroot.h"

#include <QDir>
#include <QFileInfo>

namespace {
bool usable(const QString &dir) {
    return !dir.isEmpty() && QFileInfo(dir + "/index.html").isFile();
}
}

namespace WebRoot {

QString find(const QString &appDir) {
    QStringList candidates{qEnvironmentVariable("OT_WEB_DIR"), appDir + "/../share/obelisk-tracker/web"};
#ifdef OT_SOURCE_WEB
    candidates << QStringLiteral(OT_SOURCE_WEB);
#endif
    for (const QString &dir : candidates) {
        if (usable(dir))
            return QDir(dir).canonicalPath();
    }
    return {};
}

QString resolve(const QString &root, const QString &urlPath) {
    if (root.isEmpty() || urlPath.contains("..") || urlPath.contains('\\'))
        return {};
    QString rel = urlPath;
    while (rel.startsWith('/'))
        rel.remove(0, 1);
    if (rel.isEmpty())
        rel = "index.html";
    const QString path = QDir::cleanPath(root + '/' + rel);
    if (!path.startsWith(root + '/'))
        return {};
    const QFileInfo info(path);
    if (!info.isFile())
        return {};
    const QString real = info.canonicalFilePath();
    return real.startsWith(QDir(root).canonicalPath() + '/') ? real : QString();
}

QByteArray mime(const QString &path) {
    const QString p = path.toLower();
    if (p.endsWith(".html"))
        return "text/html";
    if (p.endsWith(".js"))
        return "text/javascript";
    if (p.endsWith(".css"))
        return "text/css";
    if (p.endsWith(".json"))
        return "application/json";
    if (p.endsWith(".png"))
        return "image/png";
    if (p.endsWith(".svg"))
        return "image/svg+xml";
    if (p.endsWith(".ttf"))
        return "font/ttf";
    if (p.endsWith(".woff2"))
        return "font/woff2";
    return "application/octet-stream";
}

}
