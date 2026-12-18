#include "jobs.h"

#include <QDateTime>
#include <QJsonDocument>
#include <QJsonObject>
#include <QRegularExpression>

namespace {
const QString RECEIVER = QStringLiteral("com.xaika.freebie.PcReceiver");
const QString ACTION_EXPORT = QStringLiteral("com.xaika.freebie.PC_EXPORT");
const QString ACTION_CARDS = QStringLiteral("com.xaika.freebie.PC_CARDS");
}

Jobs::Jobs(const QString &adb, QObject *parent) : QObject(parent), m_adb(adb) {
    m_poll.setInterval(1000);
    m_poll.setSingleShot(true);
    connect(&m_poll, &QTimer::timeout, this, &Jobs::poll);
}

Jobs::~Jobs() {
    if (m_process) {
        m_process->disconnect(this);
        m_process->kill();
        m_process->waitForFinished(1000);
    }
}

QString Jobs::pickPackage(const QString &queryOutput) {
    QString dev;
    static const QRegularExpression line("^([\\w.]+)/(?:\\.PcReceiver|com\\.xaika\\.freebie\\.PcReceiver)$");
    for (const QString &raw : queryOutput.split('\n')) {
        const auto m = line.match(raw.trimmed());
        if (!m.hasMatch())
            continue;
        if (m.captured(1) == "com.xaika.freebie")
            return m.captured(1);
        if (dev.isEmpty())
            dev = m.captured(1);
    }
    return dev;
}

QString Jobs::replyState(const QString &json, QString *message) {
    const QJsonObject o = QJsonDocument::fromJson(json.toUtf8()).object();
    if (message)
        *message = o.value("message").toString();
    return o.value("state").toString();
}

QString Jobs::path(const QString &suffix) const {
    return QStringLiteral("/sdcard/Android/data/%1/files/pc/%2%3").arg(m_package, m_id, suffix);
}

bool Jobs::start(const QString &kind, const QString &serial) {
    if (running() || serial.isEmpty() || (kind != "export" && kind != "cards"))
        return false;
    m_kind = kind;
    m_serial = serial;
    m_package.clear();
    m_id = kind.left(1) + QString::number(QDateTime::currentMSecsSinceEpoch());
    if (!m_timeout)
        m_timeout = kind == "cards" ? 240000 : 90000;
    emit runningChanged();
    const QString action = kind == "cards" ? ACTION_CARDS : ACTION_EXPORT;
    shell({"cmd", "package", "query-receivers", "--components", "-a", action}, [this, action](const QString &out) {
        m_package = pickPackage(out);
        if (m_package.isEmpty())
            return finish(tr("Obelisk Tracker on the phone is too old or not installed: update it"));
        shell({"am", "broadcast", "-n", m_package + "/" + RECEIVER, "-a", action, "--es", "id", m_id}, [this](const QString &) {
            m_clock.start();
            m_poll.start();
        });
    });
    return true;
}

void Jobs::shell(const QStringList &args, std::function<void(const QString &)> done) {
    auto *process = new QProcess(this);
    m_process = process;
    process->setProcessChannelMode(QProcess::MergedChannels);
    connect(process, &QProcess::errorOccurred, this, [this, process](QProcess::ProcessError error) {
        if (error != QProcess::FailedToStart)
            return;
        if (m_process == process)
            m_process = nullptr;
        process->deleteLater();
        finish(tr("adb not found: install android-tools"));
    });
    connect(process, &QProcess::finished, this, [this, process, done](int code) {
        if (m_process == process)
            m_process = nullptr;
        const QString out = QString::fromUtf8(process->readAll());
        process->deleteLater();
        if (!running())
            return;
        if (code != 0 && out.contains("error:"))
            return finish(tr("The phone disconnected"));
        done(out);
    });
    process->start(m_adb, QStringList{"-s", m_serial, "shell"} + args);
}

void Jobs::poll() {
    if (!running())
        return;
    shell({"cat", path(".json")}, [this](const QString &out) {
        QString message;
        const QString state = replyState(out, &message);
        if (state == "fail")
            return finish(message.isEmpty() ? tr("The phone could not do it") : message);
        if (state != "ok") {
            if (m_clock.elapsed() > m_timeout)
                return finish(tr("The phone did not answer in time"));
            return m_poll.start();
        }
        shell({"cat", path(".data")}, [this](const QString &data) {
            const QString kind = m_kind;
            shell({"rm", "-f", path(".json"), path(".data")}, [this](const QString &) { finish(QString()); });
            if (kind == "export")
                emit exportReady(data);
            else
                emit cardsReady(data);
        });
    });
}

void Jobs::finish(const QString &error) {
    if (!running())
        return;
    m_poll.stop();
    m_kind.clear();
    m_timeout = 0;
    emit runningChanged();
    if (!error.isEmpty())
        emit failed(error);
}
