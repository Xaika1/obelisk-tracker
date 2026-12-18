#pragma once

#include <QObject>
#include <QProcess>
#include <QStringList>
#include <QTimer>
#include <functional>

class Profiles;

class Phone : public QObject {
    Q_OBJECT
    Q_PROPERTY(QString state READ state NOTIFY changed)
    Q_PROPERTY(bool connected READ connected NOTIFY changed)
    Q_PROPERTY(QString text READ text NOTIFY changed)
    Q_PROPERTY(QString device READ device NOTIFY changed)
    Q_PROPERTY(QString serial READ serial NOTIFY changed)
    Q_PROPERTY(bool pairing READ pairing NOTIFY changed)
    Q_PROPERTY(QStringList qr READ qr NOTIFY changed)

public:
    explicit Phone(Profiles *profiles, const QString &adb = {}, QObject *parent = nullptr);
    ~Phone() override;

    QString state() const { return m_state; }
    bool connected() const { return m_state == "connected"; }
    QString text() const;
    QString device() const;
    QString address() const;
    QString serial() const { return m_serial; }
    bool pairing() const { return !m_pairName.isEmpty(); }
    QStringList qr() const { return m_qr; }
    QString adb() const { return m_adb; }

    Q_INVOKABLE void startPairing();
    void startPairing(const QString &name, const QString &password);
    Q_INVOKABLE void cancelPairing();
    Q_INVOKABLE void forget();
    void setInterval(int ms);

signals:
    void changed();
    void paired();

private:
    void tick();
    void schedule();
    void run(const QStringList &args, std::function<void(const QString &)> done);
    void setState(const QString &state);
    void pairStep();
    void connectStep();
    void tryConnect(QStringList addresses);
    void profileChanged();

    Profiles *m_profiles;
    QString m_adb;
    QString m_state = "none";
    QString m_serial;
    QString m_pairName;
    QString m_pairPassword;
    QStringList m_qr;
    QString m_lastDevice;
    QTimer m_timer;
    QProcess *m_process = nullptr;
    int m_interval = 4000;
    bool m_started = false;
};
