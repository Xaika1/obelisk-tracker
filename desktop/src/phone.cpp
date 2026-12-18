#include "phone.h"

#include <QRandomGenerator>

#include "adb.h"
#include "profiles.h"

namespace {
QString randomText(int length, const char *alphabet) {
    const int size = int(qstrlen(alphabet));
    QString out;
    for (int i = 0; i < length; ++i)
        out += QChar(alphabet[QRandomGenerator::system()->bounded(size)]);
    return out;
}
}

Phone::Phone(Profiles *profiles, const QString &adb, QObject *parent)
    : QObject(parent), m_profiles(profiles),
      m_adb(!adb.isEmpty() ? adb : qEnvironmentVariableIsSet("OT_ADB") ? qEnvironmentVariable("OT_ADB") : QStringLiteral("adb")) {
    m_timer.setSingleShot(true);
    connect(&m_timer, &QTimer::timeout, this, &Phone::tick);
    connect(m_profiles, &Profiles::changed, this, &Phone::profileChanged);
    m_lastDevice = device();
    QTimer::singleShot(0, this, &Phone::tick);
}

Phone::~Phone() {
    if (m_process) {
        m_process->disconnect(this);
        m_process->kill();
        m_process->waitForFinished(1000);
    }
}

QString Phone::text() const {
    if (m_state == "noadb")
        return tr("adb not found: install android-tools");
    if (m_state == "connected")
        return tr("Phone connected");
    if (m_state == "pairing")
        return tr("Waiting for the phone on the network…");
    if (m_state == "searching")
        return tr("Looking for the phone…");
    return tr("Phone not connected");
}

QString Phone::address() const {
    for (const auto &e : m_profiles->entries())
        if (e.id == m_profiles->current())
            return e.address;
    return {};
}

QString Phone::device() const {
    for (const auto &e : m_profiles->entries())
        if (e.id == m_profiles->current())
            return e.device;
    return {};
}

void Phone::setInterval(int ms) {
    m_interval = ms;
    if (!m_process) {
        m_timer.stop();
        tick();
    }
}

void Phone::startPairing() {
    startPairing("obelisk-" + randomText(6, "abcdefghijkmnpqrstuvwxyz23456789"),
                 randomText(10, "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"));
}

void Phone::startPairing(const QString &name, const QString &password) {
    m_pairName = name;
    m_pairPassword = password;
    m_qr = Adb::qrRows(Adb::pairingCode(name, password));
    if (m_state != "noadb")
        setState("pairing");
    emit changed();
    if (!m_process) {
        m_timer.stop();
        tick();
    }
}

void Phone::cancelPairing() {
    if (m_pairName.isEmpty())
        return;
    m_pairName.clear();
    m_pairPassword.clear();
    m_qr.clear();
    setState(device().isEmpty() ? "none" : "searching");
    emit changed();
}

void Phone::forget() {
    if (!m_serial.isEmpty())
        QProcess::startDetached(m_adb, {"disconnect", m_serial});
    m_serial.clear();
    m_lastDevice.clear();
    m_profiles->setDevice(m_profiles->current(), QString());
    setState("none");
}

void Phone::profileChanged() {
    if (device() == m_lastDevice)
        return;
    m_lastDevice = device();
    m_serial.clear();
    if (m_state != "noadb" && m_state != "pairing")
        setState(device().isEmpty() ? "none" : "searching");
    if (!m_process) {
        m_timer.stop();
        tick();
    }
}

void Phone::setState(const QString &state) {
    if (m_state == state)
        return;
    m_state = state;
    emit changed();
}

void Phone::schedule() {
    m_timer.start(pairing() ? qMin(m_interval, 1000) : m_interval);
}

void Phone::run(const QStringList &args, std::function<void(const QString &)> done) {
    auto *process = new QProcess(this);
    m_process = process;
    process->setProcessChannelMode(QProcess::MergedChannels);
    connect(process, &QProcess::errorOccurred, this, [this, process](QProcess::ProcessError error) {
        if (error != QProcess::FailedToStart)
            return;
        if (m_process == process)
            m_process = nullptr;
        process->deleteLater();
        setState("noadb");
        schedule();
    });
    connect(process, &QProcess::finished, this, [this, process, done] {
        if (m_process == process)
            m_process = nullptr;
        const QString out = QString::fromUtf8(process->readAll());
        process->deleteLater();
        if (m_state == "noadb")
            setState(pairing() ? "pairing" : device().isEmpty() ? "none" : "searching");
        done(out);
    });
    process->start(m_adb, args);
}

void Phone::tick() {
    if (m_process)
        return;
    if (!m_started || m_state == "noadb") {
        run({"start-server"}, [this](const QString &) {
            m_started = true;
            tick();
        });
        return;
    }
    if (pairing()) {
        pairStep();
        return;
    }
    if (device().isEmpty()) {
        if (m_state != "noadb")
            setState("none");
        schedule();
        return;
    }
    connectStep();
}

void Phone::pairStep() {
    run({"mdns", "services"}, [this](const QString &out) {
        if (!pairing())
            return schedule();
        for (const auto &s : Adb::parseMdns(out)) {
            if (s.type != "_adb-tls-pairing" || s.name.section(' ', 0, 0) != m_pairName)
                continue;
            run({"pair", s.address, m_pairPassword}, [this](const QString &result) {
                const QString guid = Adb::pairedGuid(result);
                if (guid.isEmpty())
                    return schedule();
                m_pairName.clear();
                m_pairPassword.clear();
                m_qr.clear();
                m_lastDevice = Adb::deviceKey(guid);
                m_profiles->setDevice(m_profiles->current(), m_lastDevice);
                setState("searching");
                emit changed();
                emit paired();
                connectStep();
            });
            return;
        }
        schedule();
    });
}

void Phone::connectStep() {
    const QString key = device();
    run({"devices"}, [this, key](const QString &out) {
        if (key != device())
            return schedule();
        const auto devices = Adb::parseDevices(out);
        for (auto it = devices.begin(); it != devices.end(); ++it) {
            const bool mine = it.key() == m_serial || it.key().startsWith(key + "-");
            if (mine && it.value() == "device") {
                m_serial = it.key();
                emit changed();
                setState("connected");
                if (!address().isEmpty())
                    return schedule();
                return run({"mdns", "services"}, [this, key](const QString &mdns) {
                    for (const auto &s : Adb::parseMdns(mdns))
                        if (key == device() && s.type == "_adb-tls-connect" && Adb::deviceKey(s.name) == key) {
                            m_profiles->setAddress(m_profiles->current(), s.address);
                            break;
                        }
                    schedule();
                });
            }
        }
        if (m_state == "connected" || m_state == "none")
            setState("searching");
        run({"mdns", "services"}, [this, key](const QString &mdns) {
            if (key != device())
                return schedule();
            QStringList addresses;
            for (const auto &s : Adb::parseMdns(mdns))
                if (s.type == "_adb-tls-connect" && Adb::deviceKey(s.name) == key && !addresses.contains(s.address))
                    addresses << s.address;
            const QString last = address();
            if (!last.isEmpty() && !addresses.contains(last))
                addresses << last;
            tryConnect(addresses);
        });
    });
}

void Phone::tryConnect(QStringList addresses) {
    if (addresses.isEmpty())
        return schedule();
    const QString address = addresses.takeFirst();
    run({"connect", address}, [this, address, addresses](const QString &out) {
        if (!Adb::connectedOk(out))
            return tryConnect(addresses);
        m_serial = address;
        m_profiles->setAddress(m_profiles->current(), address);
        emit changed();
        setState("connected");
        schedule();
    });
}
