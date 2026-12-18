#include <QDir>
#include <QFile>
#include <QJsonDocument>
#include <QJsonObject>
#include <QLocalServer>
#include <QLocalSocket>
#include <QQmlApplicationEngine>
#include <QQmlContext>
#include <QQuickItem>
#include <QQuickStyle>
#include <QQuickWindow>
#include <QRegularExpression>
#include <QTemporaryDir>
#include <QtTest>
#include <QQuickWebEngineProfile>
#include <QtWebEngineQuick>

#include "adb.h"
#include "backend.h"
#include "jobs.h"
#include "phone.h"
#include "profiles.h"
#include "webprofiles.h"
#include "webroot.h"
#include "theme.h"
#include "translator.h"

namespace {

bool write(const QString &path, const QByteArray &contents) {
    QFile file(path);
    return file.open(QIODevice::WriteOnly) && file.write(contents) == contents.size();
}

int lines(const QString &path) {
    QFile file(path);
    return file.open(QIODevice::ReadOnly) ? file.readAll().count('\n') : 0;
}

QQuickItem *item(QQuickItem *from, const QString &name) {
    for (auto *child : from->childItems()) {
        if (child->objectName() == name)
            return child;
        if (auto *found = item(child, name))
            return found;
    }
    return nullptr;
}

QString fakeHyprctl(const QString &directory) {
    const QString command = directory + "/hyprctl";
    write(command, "#!/bin/bash\necho >> '" + directory.toUtf8() + "/calls'\ncat '" + directory.toUtf8()
                       + "/response.json'\n");
    QFile::setPermissions(command, QFile::ReadOwner | QFile::WriteOwner | QFile::ExeOwner);
    return command;
}

QString fakeAdb(const QString &directory) {
    const QString command = directory + "/adb";
    const QByteArray d = directory.toUtf8();
    write(command, "#!/bin/bash\nd='" + d + "'\necho \"$*\" >> \"$d/calls\"\ncase \"$1\" in\n"
                   "mdns) echo 'List of discovered mdns services'; cat \"$d/mdns\" 2>/dev/null ;;\n"
                   "pair) [ \"$3\" = \"$(cat \"$d/password\" 2>/dev/null)\" ] && echo \"Successfully paired to $2 [guid=adb-SER123-abcdef]\" || echo 'Failed: Wrong password' ;;\n"
                   "connect) if [ -f \"$d/refuse-$2\" ]; then echo \"failed to connect to $2\"; else echo \"connected to $2\"; printf '%s\\tdevice\\n' \"$2\" > \"$d/devices\"; fi ;;\n"
                   "devices) echo 'List of devices attached'; cat \"$d/devices\" 2>/dev/null ;;\n"
                   "esac\n");
    QFile::setPermissions(command, QFile::ReadOwner | QFile::WriteOwner | QFile::ExeOwner);
    return command;
}

QString fakePhone(const QString &directory) {
    const QString command = directory + "/adb";
    const QByteArray d = directory.toUtf8();
    write(command, "#!/bin/bash\nd='" + d + "'\necho \"$*\" >> \"$d/calls\"\n"
                   "[ \"$1\" = -s ] && { [ -f \"$d/gone\" ] && { echo \"error: device '$2' not found\"; exit 1; }; shift 2; }\n"
                   "[ \"$1\" = shell ] || exit 0\nshift\n"
                   "case \"$1\" in\n"
                   "cmd) cat \"$d/receivers\" 2>/dev/null ;;\n"
                   "am) id=\"${@: -1}\"; pkg=\"${4%%/*}\"; dir=\"$d/sdcard/Android/data/$pkg/files/pc\"; mkdir -p \"$dir\";\n"
                   "    printf '{\"state\":\"running\"}' > \"$dir/$id.json\";\n"
                   "    [ -f \"$d/reply.json\" ] && ( sleep 0.2; cp \"$d/reply.data\" \"$dir/$id.data\" 2>/dev/null; cp \"$d/reply.json\" \"$dir/$id.json\" ) >/dev/null 2>&1 &\n"
                   "    echo 'Broadcast completed: result=0' ;;\n"
                   "cat) cat \"$d$2\" 2>/dev/null || { echo \"cat: $2: No such file or directory\"; exit 1; } ;;\n"
                   "rm) shift 2; for f; do rm -f \"$d$f\"; done ;;\n"
                   "esac\n");
    QFile::setPermissions(command, QFile::ReadOwner | QFile::WriteOwner | QFile::ExeOwner);
    return command;
}

int count(const QString &path, const QString &line) {
    QFile file(path);
    if (!file.open(QIODevice::ReadOnly))
        return 0;
    return QString::fromUtf8(file.readAll()).split('\n').count(line);
}

QJsonObject readCatalog(const QString &path) {
    QFile file(path);
    return file.open(QIODevice::ReadOnly) ? QJsonDocument::fromJson(file.readAll()).object() : QJsonObject();
}

QStringList placeholders(const QString &text) {
    static const QRegularExpression placeholder("%L?(?:[1-9][0-9]?|n)");
    QStringList found;
    for (auto it = placeholder.globalMatch(text); it.hasNext();)
        found << it.next().captured();
    found.sort();
    return found;
}

QMap<QString, bool> translatables(const QString &folder, QStringList *problems) {
    QMap<QString, bool> found;
    for (const QFileInfo &info : QDir(folder).entryInfoList({"*.qml", "*.js", "*.cpp", "*.h"}, QDir::Files)) {
        QFile file(info.filePath());
        if (!file.open(QIODevice::ReadOnly))
            continue;
        const QString code = QString::fromUtf8(file.readAll());
        qsizetype i = 0;
        auto literal = [&](QString *text) {
            const QChar quote = code[i++];
            for (; i < code.size() && code[i] != quote; ++i) {
                if (code[i] == '\\' && i + 1 < code.size()) {
                    const QChar escaped = code[++i];
                    const int digits = escaped == 'u' ? 4 : escaped == 'x' ? 2 : 0;
                    bool hex = false;
                    const ushort unit = code.mid(i + 1, digits).toUShort(&hex, 16);
                    if (digits && hex) {
                        *text += QChar(unit);
                        i += digits;
                    } else {
                        *text += escaped == 'n' ? QChar('\n') : escaped == 't' ? QChar('\t') : escaped;
                    }
                } else {
                    *text += code[i];
                }
            }
            ++i;
        };
        auto skipSpace = [&] {
            while (i < code.size() && code[i].isSpace())
                ++i;
        };
        while (i < code.size()) {
            const QChar c = code[i];
            if (code.mid(i, 2) == "//") {
                i = code.indexOf('\n', i);
                if (i < 0)
                    break;
            } else if (code.mid(i, 2) == "/*") {
                i = code.indexOf("*/", i + 2);
                if (i < 0)
                    break;
                i += 2;
            } else if (c == '"' || c == '\'') {
                QString skipped;
                literal(&skipped);
            } else if (c.isLetter() || c == '_') {
                const qsizetype start = i;
                while (i < code.size() && (code[i].isLetterOrNumber() || code[i] == '_'))
                    ++i;
                const QString word = code.mid(start, i - start);
                skipSpace();
                if ((word != "qsTr" && word != "tr") || i >= code.size() || code[i] != '(')
                    continue;
                ++i;
                skipSpace();
                if (i >= code.size() || (code[i] != '"' && code[i] != '\'')) {
                    *problems << info.fileName() + ": not a literal: " + code.mid(start, 40);
                    continue;
                }
                QString text;
                do {
                    literal(&text);
                    skipSpace();
                } while (i < code.size() && code[i] == '"');
                int depth = 0, commas = 0;
                while (i < code.size()) {
                    const QChar d = code[i];
                    if (d == '"' || d == '\'') {
                        QString skipped;
                        literal(&skipped);
                        continue;
                    }
                    if (d == '(' || d == '[' || d == '{')
                        ++depth;
                    else if ((d == ')' || d == ']' || d == '}') && depth-- == 0)
                        break;
                    else if (d == ',' && depth == 0)
                        ++commas;
                    ++i;
                }
                found[text] = found.value(text) || commas >= 2;
            } else {
                ++i;
            }
        }
    }
    return found;
}

}

class ObeliskTrackerTests : public QObject {
    Q_OBJECT

private slots:
    void initTestCase() { QQuickStyle::setStyle("Material"); }

    void profilesStartWithOneAndPersist() {
        QTemporaryDir dir;
        QString added;
        {
            Profiles p(dir.path());
            QCOMPARE(p.list().size(), 1);
            QCOMPARE(p.current(), QString("main"));
            QVERIFY(p.entries().at(0).name.isEmpty());
            QCOMPARE(p.list().at(0).toMap().value("name").toString(), QString("My phone"));
            QVERIFY(p.add("  ").isEmpty());
            added = p.add("Friend");
            QVERIFY(!added.isEmpty());
            QCOMPARE(p.current(), added);
            QCOMPARE(p.currentIndex(), 1);
            QVERIFY(p.rename(added, "Friend A54"));
            QVERIFY(p.setDevice(added, "adb-123"));
            QVERIFY(!p.select("nope"));
        }
        Profiles again(dir.path());
        QCOMPARE(again.list().size(), 2);
        QCOMPARE(again.current(), added);
        QCOMPARE(again.entries().at(1).name, QString("Friend A54"));
        QCOMPARE(again.entries().at(1).device, QString("adb-123"));
        QVERIFY(again.select("main"));
        QVERIFY(again.remove(added));
        QVERIFY(!again.remove("main"));
        QCOMPARE(again.current(), QString("main"));
    }

    void profilesSkipBrokenEntries() {
        QTemporaryDir dir;
        QVERIFY(write(dir.path() + "/profiles.json", R"({"current":"x","profiles":[{"id":"a","name":"A"},{"id":"a"},{"name":"no id"}]})"));
        Profiles p(dir.path());
        QCOMPARE(p.list().size(), 1);
        QCOMPARE(p.current(), QString("a"));
    }

    void webRootServesOnlyItsFiles() {
        QTemporaryDir dir;
        QVERIFY(QDir(dir.path()).mkpath("web/js"));
        QVERIFY(write(dir.path() + "/web/index.html", "<html>"));
        QVERIFY(write(dir.path() + "/web/js/app.js", "x"));
        QVERIFY(write(dir.path() + "/secret.txt", "no"));
        const QString root = QDir(dir.path() + "/web").canonicalPath();
        QCOMPARE(WebRoot::resolve(root, "/"), root + "/index.html");
        QCOMPARE(WebRoot::resolve(root, "/js/app.js"), root + "/js/app.js");
        QVERIFY(WebRoot::resolve(root, "/../secret.txt").isEmpty());
        QVERIFY(WebRoot::resolve(root, "/js/../../secret.txt").isEmpty());
        QVERIFY(WebRoot::resolve(root, "/missing.js").isEmpty());
        QVERIFY(WebRoot::resolve(QString(), "/index.html").isEmpty());
        QVERIFY(QFile::link(dir.path() + "/secret.txt", root + "/link.txt"));
        QVERIFY(WebRoot::resolve(root, "/link.txt").isEmpty());
        QCOMPARE(WebRoot::mime("a/B.JS"), QByteArray("text/javascript"));
        QCOMPARE(WebRoot::mime("x.json"), QByteArray("application/json"));
        QCOMPARE(WebRoot::mime("x.bin"), QByteArray("application/octet-stream"));
        qputenv("OT_WEB_DIR", root.toUtf8());
        QCOMPARE(WebRoot::find("/nowhere"), root);
        qunsetenv("OT_WEB_DIR");
    }

    void bridgeMessagesReachTheBackend() {
        Backend backend("/web");
        QSignalSpy notices(&backend, &Backend::notice);
        QVERIFY(!backend.bridgeMessage("hello"));
        QVERIFY(!backend.bridgeMessage("OTBRIDGE {\"name\":\"other\"}"));
        QVERIFY(backend.bridgeMessage("OTBRIDGE {\"name\":\"exportStats\"}"));
        QVERIFY(backend.bridgeMessage("OTBRIDGE {\"name\":\"scanCards\"}"));
        QCOMPARE(notices.size(), 2);
        QSignalSpy languages(&backend, &Backend::languageRequested);
        QVERIFY(backend.bridgeMessage("OTBRIDGE {\"name\":\"lang\",\"value\":\"ru\"}"));
        QCOMPARE(languages.size(), 1);
        QCOMPARE(languages.at(0).at(0).toString(), QString("ru"));
        QVERIFY(backend.stateScript().contains("\"enabled\":false"));
        QCOMPARE(backend.webUrl(), QString("ot://app/index.html"));
    }

    void adbOutputIsParsed() {
        const auto services = Adb::parseMdns("List of discovered mdns services\n"
                                             "adb-119022544U000231-q8V5qX\t_adb-tls-connect._tcp\t192.168.1.117:45495\n"
                                             "adb-119022544U000231-q8V5qX (2)\t_adb-tls-connect._tcp\t192.168.1.117:32795\n"
                                             "obelisk-abc\t_adb-tls-pairing._tcp.\t192.168.1.117:40001\n\n");
        QCOMPARE(services.size(), 3);
        QCOMPARE(services[1].address, QString("192.168.1.117:32795"));
        QCOMPARE(services[2].type, QString("_adb-tls-pairing"));
        QCOMPARE(Adb::deviceKey(services[0].name), QString("adb-119022544U000231"));
        QCOMPARE(Adb::deviceKey(services[1].name), QString("adb-119022544U000231"));
        QCOMPARE(Adb::deviceKey("adb-119022544U000231-q8V5qX._adb-tls-connect._tcp"), QString("adb-119022544U000231"));
        QCOMPARE(Adb::deviceKey("192.168.1.5:5555"), QString("192"));

        const auto devices = Adb::parseDevices("List of devices attached\n192.168.1.117:45495\tdevice\nx\toffline\n\n");
        QCOMPARE(devices.size(), 2);
        QCOMPARE(devices.value("x"), QString("offline"));

        QCOMPARE(Adb::pairedGuid("Successfully paired to 1.2.3.4:5 [guid=adb-AB-cd]"), QString("adb-AB-cd"));
        QVERIFY(Adb::pairedGuid("Failed: Wrong password or connection was dropped.").isEmpty());
        QVERIFY(Adb::connectedOk("connected to 1.2.3.4:5"));
        QVERIFY(Adb::connectedOk("already connected to 1.2.3.4:5"));
        QVERIFY(!Adb::connectedOk("failed to connect to '1.2.3.4:5': Connection refused"));

        QCOMPARE(Adb::pairingCode("obelisk-a", "PW"), QString("WIFI:T:ADB;S:obelisk-a;P:PW;;"));
        const QStringList rows = Adb::qrRows(Adb::pairingCode("obelisk-a", "PW"));
        QVERIFY(rows.size() >= 21);
        for (const QString &row : rows)
            QCOMPARE(row.size(), rows.size());
        QCOMPARE(rows[0].left(7), QString("1111111"));
    }

    void phonePairsConnectsAndReconnects() {
        QTemporaryDir dir;
        const QString adb = fakeAdb(dir.path());
        QVERIFY(write(dir.path() + "/password", "PW"));
        Profiles profiles(dir.path() + "/data");
        Phone phone(&profiles, adb);
        phone.setInterval(30);
        QTRY_COMPARE(phone.state(), QString("none"));
        QVERIFY(!phone.connected());

        QSignalSpy paired(&phone, &Phone::paired);
        phone.startPairing("obelisk-test", "PW");
        QCOMPARE(phone.state(), QString("pairing"));
        QVERIFY(phone.pairing());
        QVERIFY(phone.qr().size() >= 21);
        QTest::qWait(150);
        QVERIFY(!phone.connected());

        QVERIFY(write(dir.path() + "/mdns", "obelisk-other\t_adb-tls-pairing._tcp\t10.0.0.5:40000\n"
                                            "obelisk-test\t_adb-tls-pairing._tcp\t10.0.0.5:40001\n"
                                            "adb-SER123-abcdef (2)\t_adb-tls-connect._tcp\t10.0.0.5:30000\n"
                                            "adb-SER123-abcdef\t_adb-tls-connect._tcp\t10.0.0.5:40555\n"));
        QVERIFY(write(dir.path() + "/refuse-10.0.0.5:30000", ""));
        QTRY_COMPARE(paired.size(), 1);
        QTRY_VERIFY(phone.connected());
        QVERIFY(!phone.pairing());
        QVERIFY(phone.qr().isEmpty());
        QCOMPARE(phone.device(), QString("adb-SER123"));
        QCOMPARE(profiles.entries().at(0).device, QString("adb-SER123"));
        QCOMPARE(phone.serial(), QString("10.0.0.5:40555"));
        QCOMPARE(phone.text(), QString("Phone connected"));
        QCOMPARE(count(dir.path() + "/calls", "pair 10.0.0.5:40001 PW"), 1);
        QCOMPARE(count(dir.path() + "/calls", "connect 10.0.0.5:30000"), 1);

        QCOMPARE(profiles.entries().at(0).address, QString("10.0.0.5:40555"));
        QFile::remove(dir.path() + "/devices");
        QTRY_VERIFY(count(dir.path() + "/calls", "connect 10.0.0.5:40555") >= 2);
        QTRY_VERIFY(phone.connected());

        QFile::remove(dir.path() + "/mdns");
        QFile::remove(dir.path() + "/devices");
        QTRY_VERIFY(count(dir.path() + "/calls", "connect 10.0.0.5:40555") >= 3);
        QTRY_VERIFY(phone.connected());
        QCOMPARE(phone.serial(), QString("10.0.0.5:40555"));

        QVERIFY(profiles.setAddress("main", QString()));
        QVERIFY(write(dir.path() + "/devices", "adb-SER123-abcdef._adb-tls-connect._tcp\tdevice\n"));
        QVERIFY(write(dir.path() + "/mdns", "adb-SER123-abcdef\t_adb-tls-connect._tcp\t10.0.0.5:40777\n"));
        QTRY_COMPARE(phone.serial(), QString("adb-SER123-abcdef._adb-tls-connect._tcp"));
        QTRY_COMPARE(profiles.entries().at(0).address, QString("10.0.0.5:40777"));
        QVERIFY(write(dir.path() + "/devices", "10.0.0.5:40555\tdevice\n"));
        QTRY_COMPARE(phone.serial(), QString("10.0.0.5:40777"));
        QVERIFY(phone.connected());

        Backend backend("/web", &phone);
        QVERIFY(backend.connected());
        QCOMPARE(backend.serial(), phone.serial());
        QVERIFY(backend.stateScript().contains("\"enabled\":true"));

        const QString friendId = profiles.add("Friend");
        QTRY_COMPARE(phone.state(), QString("none"));
        QVERIFY(phone.serial().isEmpty());
        QVERIFY(profiles.select("main"));
        QTRY_VERIFY(phone.connected());

        phone.forget();
        QCOMPARE(phone.state(), QString("none"));
        QVERIFY(profiles.entries().at(0).device.isEmpty());
        QVERIFY(!friendId.isEmpty());
    }

    void phonePairingCanBeCancelledAndRetried() {
        QTemporaryDir dir;
        const QString adb = fakeAdb(dir.path());
        QVERIFY(write(dir.path() + "/password", "RIGHT"));
        QVERIFY(write(dir.path() + "/mdns", "obelisk-x\t_adb-tls-pairing._tcp\t10.0.0.9:40001\n"));
        Profiles profiles(dir.path() + "/data");
        Phone phone(&profiles, adb);
        phone.setInterval(30);
        phone.startPairing("obelisk-x", "WRONG");
        QTRY_VERIFY(count(dir.path() + "/calls", "pair 10.0.0.9:40001 WRONG") >= 2);
        QVERIFY(phone.pairing());
        phone.cancelPairing();
        QVERIFY(!phone.pairing());
        QCOMPARE(phone.state(), QString("none"));
        phone.cancelPairing();
        phone.startPairing();
        QVERIFY(phone.pairing());
        QVERIFY(phone.qr().size() >= 21);
    }

    void jobsPickTheReceiverAndReadReplies() {
        QCOMPARE(Jobs::pickPackage("com.xaika.freebie.dev/com.xaika.freebie.PcReceiver\n"), QString("com.xaika.freebie.dev"));
        QCOMPARE(Jobs::pickPackage("com.xaika.freebie.dev/com.xaika.freebie.PcReceiver\ncom.xaika.freebie/.PcReceiver\n"), QString("com.xaika.freebie"));
        QVERIFY(Jobs::pickPackage("No receivers found").isEmpty());
        QString message;
        QCOMPARE(Jobs::replyState("{\"state\":\"fail\",\"message\":\"бот занят\"}", &message), QString("fail"));
        QCOMPARE(message, QString("бот занят"));
        QVERIFY(Jobs::replyState("cat: x: No such file", nullptr).isEmpty());
    }

    void jobsExportAndCardsComeBackFromThePhone() {
        QTemporaryDir dir;
        const QString adb = fakePhone(dir.path());
        QVERIFY(write(dir.path() + "/receivers", "com.xaika.freebie.dev/com.xaika.freebie.PcReceiver\n"));
        QVERIFY(write(dir.path() + "/reply.json", R"({"state":"ok","message":""})"));
        QVERIFY(write(dir.path() + "/reply.data", R"({"stats":{"worlds_unlocked":3}})"));
        Jobs jobs(adb);
        jobs.setPollInterval(50);
        QSignalSpy exported(&jobs, &Jobs::exportReady);
        QSignalSpy cards(&jobs, &Jobs::cardsReady);
        QSignalSpy failed(&jobs, &Jobs::failed);
        QVERIFY(!jobs.start("other", "S1"));
        QVERIFY(!jobs.start("export", ""));
        QVERIFY(jobs.start("export", "S1"));
        QVERIFY(jobs.running());
        QVERIFY(!jobs.start("cards", "S1"));
        QTRY_COMPARE(exported.size(), 1);
        QCOMPARE(exported.at(0).at(0).toString(), QString(R"({"stats":{"worlds_unlocked":3}})"));
        QTRY_VERIFY(!jobs.running());
        QCOMPARE(failed.size(), 0);
        QVERIFY(QDir(dir.path() + "/sdcard/Android/data/com.xaika.freebie.dev/files/pc").isEmpty());
        QFile calls(dir.path() + "/calls");
        QVERIFY(calls.open(QIODevice::ReadOnly));
        const QString log = QString::fromUtf8(calls.readAll());
        QVERIFY(log.contains("-s S1 shell am broadcast -n com.xaika.freebie.dev/com.xaika.freebie.PcReceiver -a com.xaika.freebie.PC_EXPORT --es id e"));

        QVERIFY(write(dir.path() + "/reply.data", R"({"cards":[],"message":"ok"})"));
        QVERIFY(jobs.start("cards", "S1"));
        QTRY_COMPARE(cards.size(), 1);
        QCOMPARE(cards.at(0).at(0).toString(), QString(R"({"cards":[],"message":"ok"})"));
        QTRY_VERIFY(!jobs.running());
    }

    void jobsReportProblems() {
        QTemporaryDir dir;
        const QString adb = fakePhone(dir.path());
        Jobs jobs(adb);
        jobs.setPollInterval(30);
        QSignalSpy failed(&jobs, &Jobs::failed);

        QVERIFY(jobs.start("export", "S1"));
        QTRY_COMPARE(failed.size(), 1);
        QCOMPARE(failed.at(0).at(0).toString(), QString("Obelisk Tracker on the phone is too old or not installed: update it"));

        QVERIFY(write(dir.path() + "/receivers", "com.xaika.freebie/.PcReceiver\n"));
        QVERIFY(write(dir.path() + "/reply.json", R"({"state":"fail","message":"бот занят"})"));
        QVERIFY(jobs.start("export", "S1"));
        QTRY_COMPARE(failed.size(), 2);
        QCOMPARE(failed.at(1).at(0).toString(), QString("бот занят"));

        QVERIFY(QFile::remove(dir.path() + "/reply.json"));
        jobs.setTimeout(300);
        QVERIFY(jobs.start("cards", "S1"));
        QTRY_COMPARE(failed.size(), 3);
        QCOMPARE(failed.at(2).at(0).toString(), QString("The phone did not answer in time"));

        QVERIFY(write(dir.path() + "/gone", ""));
        QVERIFY(jobs.start("export", "S1"));
        QTRY_COMPARE(failed.size(), 4);
        QCOMPARE(failed.at(3).at(0).toString(), QString("The phone disconnected"));

        Jobs none(dir.path() + "/nope");
        QSignalSpy noAdb(&none, &Jobs::failed);
        QVERIFY(none.start("export", "S1"));
        QTRY_COMPARE(noAdb.size(), 1);
        QVERIFY(!none.running());
    }

    void backendSendsResultsToTheWeb() {
        QTemporaryDir dir;
        const QString adb = fakeAdb(dir.path());
        Profiles profiles(dir.path() + "/data");
        QVERIFY(profiles.setDevice("main", "adb-SER123"));
        QVERIFY(write(dir.path() + "/devices", "adb-SER123-abcdef._adb-tls-connect._tcp\tdevice\n"));
        Phone phone(&profiles, adb);
        phone.setInterval(30);
        QTRY_VERIFY(phone.connected());
        Backend backend("/web", &phone);
        QSignalSpy scripts(&backend, &Backend::script);
        QSignalSpy notices(&backend, &Backend::notice);
        emit backend.jobs()->exportReady("{\"a\":\"x'y\"}");
        QCOMPARE(scripts.size(), 1);
        const QString js = scripts.at(0).at(0).toString();
        QVERIFY(js.contains("s.pending=t"));
        QVERIFY(js.contains("window.OT.checkPending()"));
        QVERIFY(js.contains(QStringLiteral("[\"{\\\"a\\\":\\\"x\u0027y\\\"}\"][0]")));
        emit backend.jobs()->cardsReady("{}");
        QVERIFY(scripts.at(1).at(0).toString().contains("s.cards=t"));
        emit backend.jobs()->failed("boom");
        QCOMPARE(notices.last().at(0).toString(), QString("boom"));
        QVERIFY(!backend.busy());
        QVERIFY(backend.stateScript().contains("\"running\":false"));
        backend.exportStats();
        QCOMPARE(notices.last().at(0).toString(), QString("The bot enters EXPORTSTATS on the phone…"));
        QVERIFY(backend.busy());
        backend.scanCards();
        QCOMPARE(notices.last().at(0).toString(), QString("The phone is busy with the previous command"));
        QTRY_VERIFY(!backend.busy());
        QCOMPARE(notices.last().at(0).toString(), QString("Obelisk Tracker on the phone is too old or not installed: update it"));
        backend.scanCards();
        QCOMPARE(notices.last().at(0).toString(), QString("The bot reads the cards on the phone, about a minute…"));
    }

    void phoneWithoutAdbSaysSo() {
        QTemporaryDir dir;
        Profiles profiles(dir.path() + "/data");
        Phone phone(&profiles, dir.path() + "/missing-adb");
        phone.setInterval(30);
        QTRY_COMPARE(phone.state(), QString("noadb"));
        QCOMPARE(phone.text(), QString("adb not found: install android-tools"));
        phone.startPairing("obelisk-y", "PW");
        QCOMPARE(phone.state(), QString("noadb"));
        QVERIFY(phone.qr().size() >= 21);
        const QString adb = fakeAdb(dir.path());
        QVERIFY(QFile::rename(adb, dir.path() + "/missing-adb"));
        QTRY_COMPARE(phone.state(), QString("pairing"));
        QCOMPARE(phone.text(), QString("Waiting for the phone on the network…"));
    }

    void webProfilesKeepDataOnDisk() {
        QTemporaryDir dir;
        Profiles profiles(dir.path() + "/data");
        WebProfiles web(&profiles, dir.path(), dir.path() + "/storage");
        QQuickWebEngineProfile *main = web.profile("main");
        QVERIFY(!main->isOffTheRecord());
        QCOMPARE(main->storageName(), QString("p-main"));
        QCOMPARE(main->persistentStoragePath(), dir.path() + "/storage/main");
        QCOMPARE(web.profile("main"), main);
        QVERIFY(web.profile("other") != main);
        QCOMPARE(web.current(), static_cast<QObject *>(main));
    }

    void themeFallsBack() {
        QTemporaryDir dir;
        Theme theme(dir.path());
        QCOMPARE(theme.accent(), QColor("#FFD60A"));
        QCOMPARE(theme.accentForeground(), QColor("black"));
        QVERIFY(!theme.light());
        QCOMPARE(theme.radius(), 0);
    }

    void themeReadsThePalette() {
        QTemporaryDir dir;
        QVERIFY(QDir(dir.path()).mkpath("theme"));
        QVERIFY(write(dir.path() + "/theme/colors.toml", "mode = \"light\"\n"
                                                         "theme_type = \"dark\"\n"
                                                         "accent = \"#112233\"\n"
                                                         "bg = #fafafa # paper\n"
                                                         "foreground = '#202020'\n"
                                                         "color1 = \"#aa0000\"\n"));

        Theme theme(dir.path());
        QCOMPARE(theme.accent(), QColor("#112233"));
        QCOMPARE(theme.accentForeground(), QColor("white"));
        QCOMPARE(theme.background(), QColor("#fafafa"));
        QCOMPARE(theme.foreground(), QColor("#202020"));
        QCOMPARE(theme.colors().value("red").value<QColor>(), QColor("#aa0000"));
        QVERIFY(theme.light());
    }

    void themeAsksHyprlandAgainOnlyWhenItReloads() {
        QTemporaryDir dir, hypr;
        const QString command = fakeHyprctl(hypr.path());
        QVERIFY(write(hypr.filePath("response.json"), "{\"int\":4}"));
        QLocalServer events;
        QVERIFY(events.listen(hypr.filePath("events.sock")));

        Theme theme(dir.path(), nullptr, command, events.fullServerName());
        QTRY_VERIFY(events.hasPendingConnections());
        QLocalSocket *hyprland = events.nextPendingConnection();
        QTRY_COMPARE(lines(hypr.filePath("calls")), 2);
        QTRY_COMPARE(theme.radius(), 4);

        QVERIFY(write(hypr.filePath("response.json"), "{\"int\":10}"));
        QTest::qWait(300);
        QCOMPARE(lines(hypr.filePath("calls")), 2);
        hyprland->write("activewindow>>kitty,~\nconfigrel");
        hyprland->flush();
        QTest::qWait(100);
        QCOMPARE(lines(hypr.filePath("calls")), 2);
        hyprland->write("oaded>>\n");
        QTRY_COMPARE(theme.radius(), 10);
        QCOMPARE(lines(hypr.filePath("calls")), 3);
    }

    void themeReachesHyprlandOnceItListens() {
        QTemporaryDir dir, hypr;
        const QString command = fakeHyprctl(hypr.path());
        QVERIFY(write(hypr.filePath("response.json"), "{\"int\":4}"));
        Theme theme(dir.path(), nullptr, command, hypr.filePath("events.sock"));
        QTRY_COMPARE(theme.radius(), 4);

        QVERIFY(write(hypr.filePath("response.json"), "{\"int\":8}"));
        QLocalServer events;
        QVERIFY(events.listen(hypr.filePath("events.sock")));
        QTRY_VERIFY_WITH_TIMEOUT(events.hasPendingConnections(), 5000);
        QTRY_COMPARE(theme.radius(), 8);
    }

    void translatorFallsBackToEnglish() {
        QTemporaryDir dir;
        Translator translator(dir.path() + "/language", dir.path());
        QCOMPARE(translator.language(), QString("en"));
        QVERIFY(translator.translate("Main", "Save").isNull());
    }

    void translatorFollowsTheLanguageFile() {
        QTemporaryDir dir;
        QVERIFY(write(dir.path() + "/language", "pt-BR\n"));
        QVERIFY(write(dir.path() + "/pt.json", R"({"Save": "Guardar", "Open": "Abrir"})"));
        QVERIFY(write(dir.path() + "/pt-BR.json", R"({"Save": "Salvar"})"));

        Translator translator(dir.path() + "/language", dir.path());
        QCOMPARE(translator.language(), QString("pt-BR"));
        QCOMPARE(translator.translate("Main", "Save"), QString("Salvar"));
        QCOMPARE(translator.translate("Main", "Open"), QString("Abrir"));
        QVERIFY(translator.translate("Main", "Quit").isNull());
    }

    void translatorFollowsTheTrackerLanguage() {
        QTemporaryDir dir;
        QVERIFY(write(dir.path() + "/language", "da\n"));
        QVERIFY(write(dir.path() + "/da.json", R"({"Save": "Gem"})"));
        QVERIFY(write(dir.path() + "/ru.json", R"({"Save": "Сохранить"})"));
        Translator translator(dir.path() + "/language", dir.path());
        QSignalSpy changed(&translator, &Translator::changed);
        translator.setOverride("ru");
        QCOMPARE(translator.language(), QString("ru"));
        QCOMPARE(translator.translate("Main", "Save"), QString("Сохранить"));
        translator.setOverride("ru");
        QCOMPARE(changed.size(), 1);
        translator.setOverride("../x");
        QCOMPARE(translator.language(), QString("da"));
        QCOMPARE(translator.translate("Main", "Save"), QString("Gem"));
    }

    void translatorSeesAFirstPick() {
        QTemporaryDir dir;
        QVERIFY(write(dir.path() + "/da.json", R"({"Save": "Gem"})"));
        Translator translator(dir.path() + "/omarchy/language", dir.path());
        QVERIFY(QDir(dir.path()).mkpath("omarchy"));
        QVERIFY(write(dir.path() + "/omarchy/language", "da\n"));
        QTRY_COMPARE(translator.translate("Main", "Save"), QString("Gem"));
    }

    void translatorPicksPluralForms() {
        QTemporaryDir dir;
        QVERIFY(write(dir.path() + "/language", "ru\n"));
        QVERIFY(write(dir.path() + "/en.json", R"({"%n clips": {"one": "%n clip", "other": "%n clips"},
                                                   "%n files": {"one": "%n file", "other": "%n files"}})"));
        QVERIFY(write(dir.path() + "/ru.json", R"({"%n clips": {"one": "%n клип", "few": "%n клипа", "many": "%n клипов", "other": "%n клипа"}})"));

        Translator translator(dir.path() + "/language", dir.path());
        QCOMPARE(translator.translate("Main", "%n clips", nullptr, 21), QString("%n клип"));
        QCOMPARE(translator.translate("Main", "%n clips", nullptr, 22), QString("%n клипа"));
        QCOMPARE(translator.translate("Main", "%n clips", nullptr, 25), QString("%n клипов"));
        QCOMPARE(translator.translate("Main", "%n files", nullptr, 21), QString("%n files"));
    }

    void englishCatalogListsEveryString() {
        const QString sources = QFileInfo(QFINDTESTDATA("../src/Main.qml")).absolutePath();
        QStringList problems;
        const QMap<QString, bool> used = translatables(sources, &problems);
        const QJsonObject english = readCatalog(sources + "/i18n/en.json");
        for (auto it = used.begin(); it != used.end(); ++it) {
            const QJsonValue value = english.value(it.key());
            if (value.isUndefined())
                problems << "missing from en.json: " + it.key();
            else if (it.value() && (value.toObject().keys() != QStringList{"one", "other"}
                                    || value.toObject().value("other").toString() != it.key()))
                problems << "counted, so needs its one and other forms: " + it.key();
            else if (!it.value() && value.toString() != it.key())
                problems << "should be itself: " + it.key();
        }
        for (const QString &key : english.keys())
            if (!used.contains(key))
                problems << "in en.json but no source translates it: " + key;
        QVERIFY2(problems.isEmpty(), qPrintable(problems.join('\n')));
    }

    void catalogsMatchTheEnglishOne() {
        const QString folder = QFileInfo(QFINDTESTDATA("../src/i18n/en.json")).absolutePath();
        const QJsonObject english = readCatalog(folder + "/en.json");
        QStringList problems;
        for (const QFileInfo &file : QDir(folder).entryInfoList({"*.json"}, QDir::Files)) {
            const QString code = file.completeBaseName();
            const QJsonObject catalog = readCatalog(file.filePath());
            if (catalog.isEmpty())
                problems << code + ": not a JSON object, or empty";
            QSet<QString> categories{"other", Translator::pluralCategory(code, 1000000)};
            for (long long n = 0; n <= 1000; ++n)
                categories << Translator::pluralCategory(code, n);
            for (auto it = catalog.begin(); it != catalog.end(); ++it) {
                const QString where = code + ": " + it.key() + ": ";
                const QJsonValue source = english.value(it.key());
                if (source.isUndefined()) {
                    problems << where + "not in en.json";
                } else if (source.isString()) {
                    if (!it.value().isString() || it.value().toString().isEmpty())
                        problems << where + "needs a translation";
                    else if (placeholders(it.value().toString()) != placeholders(it.key()))
                        problems << where + "has other placeholders than the English";
                } else {
                    const QJsonObject forms = it.value().toObject();
                    const QStringList wanted = placeholders(source.toObject().value("other").toString());
                    for (const QString &category : categories)
                        if (forms.value(category).toString().isEmpty())
                            problems << where + "needs its " + category + " form";
                    for (auto form = forms.begin(); form != forms.end(); ++form) {
                        const QStringList has = placeholders(form.value().toString());
                        QStringList needed = wanted;
                        if (form.key() != "other")
                            needed.removeIf([&](const QString &p) { return p.endsWith('n') && !has.contains(p); });
                        if (has != needed)
                            problems << where + form.key() + " has other placeholders than the English";
                    }
                }
            }
        }
        QVERIFY2(problems.isEmpty(), qPrintable(problems.join('\n')));
    }

    void windowLoadsAndAnswersTheKeyboard() {
        QTemporaryDir dir;
        Translator translator(dir.path() + "/language");
        QCoreApplication::installTranslator(&translator);
        Theme theme(dir.path());
        Profiles profiles(dir.path() + "/data");
        Phone phone(&profiles, fakeAdb(dir.path()));
        Backend backend(QString(), &phone);

        QQmlApplicationEngine engine;
        QStringList warnings;
        connect(&engine, &QQmlEngine::warnings, this, [&](const QList<QQmlError> &errors) {
            for (const auto &error : errors)
                warnings << error.toString();
        });
        engine.rootContext()->setContextProperty("translator", &translator);
        engine.rootContext()->setContextProperty("theme", &theme);
        engine.rootContext()->setContextProperty("backend", &backend);
        engine.rootContext()->setContextProperty("profiles", &profiles);
        engine.rootContext()->setContextProperty("phone", &phone);
        engine.rootContext()->setContextProperty("webProfiles", nullptr);
        engine.rootContext()->setContextProperty("webEnabled", false);
        engine.load(QUrl("qrc:/Main.qml"));
        QVERIFY(!engine.rootObjects().isEmpty());
        auto *window = qobject_cast<QQuickWindow *>(engine.rootObjects().first());
        QVERIFY(window);
        QVERIFY(QTest::qWaitForWindowExposed(window));
        window->requestActivate();
        QVERIFY(QTest::qWaitForWindowActive(window));

        auto *phoneLabel = item(window->contentItem(), "phone");
        QVERIFY(phoneLabel);
        QTRY_COMPARE(phoneLabel->property("text").toString(), QString("Phone not connected"));
        QVERIFY(!item(window->contentItem(), "exportButton")->property("enabled").toBool());
        QVERIFY(item(window->contentItem(), "noWeb")->property("visible").toBool());

        QTest::keyClick(window, Qt::Key_E, Qt::ControlModifier);
        auto *notice = item(window->contentItem(), "notice");
        QTRY_COMPARE(notice->property("text").toString(), QString("Connect the phone first"));

        auto *dialog = window->findChild<QObject *>("addProfileDialog");
        QTest::keyClick(window, Qt::Key_N, Qt::ControlModifier);
        QTRY_VERIFY(dialog->property("opened").toBool());
        for (const char c : QByteArray("Friend"))
            QTest::keyClick(window, c);
        QTest::keyClick(window, Qt::Key_Return);
        QTRY_COMPARE(profiles.list().size(), 2);
        QTRY_VERIFY(!dialog->property("visible").toBool());
        QCOMPARE(profiles.entries().at(1).name, QString("Friend"));
        QCOMPARE(item(window->contentItem(), "profileBox")->property("currentIndex").toInt(), 1);

        auto *pair = window->findChild<QObject *>("pairDialog");
        QVERIFY(item(window->contentItem(), "connectButton")->property("visible").toBool());
        QTest::keyClick(window, Qt::Key_L, Qt::ControlModifier);
        QTRY_VERIFY(pair->property("opened").toBool());
        QVERIFY(phone.pairing());
        QTRY_COMPARE(item(window->contentItem(), "phone")->property("text").toString(), QString("Waiting for the phone on the network…"));
        QTest::keyClick(window, Qt::Key_Escape);
        QTRY_VERIFY(!pair->property("visible").toBool());
        QVERIFY(!phone.pairing());

        auto *help = window->findChild<QObject *>("help");
        QTest::keyClick(window, Qt::Key_F1);
        QTRY_VERIFY(help->property("opened").toBool());
        QTest::keyClick(window, Qt::Key_Escape);
        QTRY_VERIFY(!help->property("visible").toBool());

        QVERIFY2(warnings.isEmpty(), qPrintable(warnings.join('\n')));
        QCoreApplication::removeTranslator(&translator);
    }
};

int main(int argc, char *argv[]) {
    QtWebEngineQuick::initialize();
    QGuiApplication app(argc, argv);
    ObeliskTrackerTests tests;
    QTEST_SET_MAIN_SOURCE_PATH
    return QTest::qExec(&tests, argc, argv);
}
#include "obelisk-tracker_tests.moc"
