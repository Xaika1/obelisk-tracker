#pragma once

#include <QElapsedTimer>
#include <QObject>
#include <QProcess>
#include <QStringList>
#include <QTimer>
#include <functional>

class Jobs : public QObject {
    Q_OBJECT
    Q_PROPERTY(bool running READ running NOTIFY runningChanged)
    Q_PROPERTY(QString kind READ kind NOTIFY runningChanged)

public:
    explicit Jobs(const QString &adb, QObject *parent = nullptr);
    ~Jobs() override;

    bool running() const { return !m_kind.isEmpty(); }
    QString kind() const { return m_kind; }
    bool start(const QString &kind, const QString &serial);
    void setPollInterval(int ms) { m_poll.setInterval(ms); }
    void setTimeout(int ms) { m_timeout = ms; }

    static QString pickPackage(const QString &queryOutput);
    static QString replyState(const QString &json, QString *message);

signals:
    void runningChanged();
    void exportReady(const QString &text);
    void cardsReady(const QString &json);
    void failed(const QString &message);

private:
    void shell(const QStringList &args, std::function<void(const QString &)> done);
    void poll();
    void finish(const QString &error);
    QString path(const QString &suffix) const;

    QString m_adb;
    QString m_kind;
    QString m_serial;
    QString m_package;
    QString m_id;
    QTimer m_poll;
    QElapsedTimer m_clock;
    int m_timeout = 0;
    QProcess *m_process = nullptr;
};
