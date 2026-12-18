
#include <QGuiApplication>
#include <QIcon>
#include <QKeySequence>
#include <QQmlApplicationEngine>
#include <QQmlContext>
#include <QQuickStyle>
#include <QQuickWindow>
#include <QTimer>
#include <QUrl>

#include <QStandardPaths>
#include <QtWebEngineQuick>

#include "backend.h"
#include "phone.h"
#include "profiles.h"
#include "schemehandler.h"
#include "webprofiles.h"
#include "webroot.h"
#include "theme.h"
#include "translator.h"

int main(int argc, char *argv[]) {
    SchemeHandler::registerScheme();
    QtWebEngineQuick::initialize();
    QGuiApplication app(argc, argv);
    app.setApplicationName("obelisk-tracker");
    app.setApplicationVersion(OT_VERSION);

    app.setDesktopFileName("obelisk-tracker");
    app.setWindowIcon(QIcon::fromTheme("obelisk-tracker", QIcon(":/obelisk-tracker.svg")));

    QQuickStyle::setStyle("Material");

    Translator translator;
    app.installTranslator(&translator);

    Theme theme;
    const QString root = WebRoot::find(QCoreApplication::applicationDirPath());
    const QString data = QStandardPaths::writableLocation(QStandardPaths::AppDataLocation);
    Profiles profiles(data);
    Phone phone(&profiles);
    Backend backend(root, &phone);
    WebProfiles webProfiles(&profiles, root, data + "/storage");

    QObject::connect(&translator, &Translator::changed, &profiles, &Profiles::changed);
    QObject::connect(&translator, &Translator::changed, &backend, &Backend::phoneChanged);
    QObject::connect(&backend, &Backend::languageRequested, &translator, &Translator::setOverride);

    QQmlApplicationEngine engine;
    QObject::connect(&translator, &Translator::changed, &engine, &QQmlEngine::retranslate);
    engine.rootContext()->setContextProperty("translator", &translator);
    engine.rootContext()->setContextProperty("theme", &theme);
    engine.rootContext()->setContextProperty("backend", &backend);
    engine.rootContext()->setContextProperty("profiles", &profiles);
    engine.rootContext()->setContextProperty("phone", &phone);
    engine.rootContext()->setContextProperty("webProfiles", &webProfiles);
    engine.rootContext()->setContextProperty("webEnabled", !root.isEmpty());
    engine.load(QUrl("qrc:/Main.qml"));
    if (engine.rootObjects().isEmpty())
        return 1;

    if (const QString shot = qEnvironmentVariable("OMARCHY_LOOK_SCREENSHOT"); !shot.isEmpty()) {
        const QStringList size = qEnvironmentVariable("OMARCHY_LOOK_SIZE").split('x');
        if (auto *window = qobject_cast<QQuickWindow *>(engine.rootObjects().constFirst()); window && size.size() == 2)
            window->resize(size[0].toInt(), size[1].toInt());
        const QStringList keys = qEnvironmentVariable("OMARCHY_LOOK_KEYS").split(' ', Qt::SkipEmptyParts);
        for (int i = 0; i < keys.size(); ++i) {
            QTimer::singleShot(800 + i * 300, &app, [&engine, key = QKeySequence(keys[i])] {
                for (QObject *shortcut : engine.rootObjects().constFirst()->findChildren<QObject *>()) {
                    if (qstrcmp(shortcut->metaObject()->className(), "QQuickShortcut") == 0
                        && shortcut->property("enabled").toBool()
                        && QKeySequence(shortcut->property("sequence").toString()) == key) {
                        QMetaObject::invokeMethod(shortcut, "activated");
                        break;
                    }
                }
            });
        }
        const int delay = qEnvironmentVariableIsSet("OMARCHY_LOOK_DELAY_MS") ? qEnvironmentVariableIntValue("OMARCHY_LOOK_DELAY_MS") : 1500;
        QTimer::singleShot(800 + keys.size() * 300 + delay, &app, [&engine, shot] {
            if (auto *window = qobject_cast<QQuickWindow *>(engine.rootObjects().constFirst()))
                window->grabWindow().save(shot);
            QCoreApplication::quit();
        });
    }

    return app.exec();
}
