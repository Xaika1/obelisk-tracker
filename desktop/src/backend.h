#pragma once

#include <QObject>
#include <QString>

class Phone;
class Jobs;

class Backend : public QObject {
    Q_OBJECT
    Q_PROPERTY(QString webUrl READ webUrl CONSTANT)
    Q_PROPERTY(QString webRoot READ webRoot CONSTANT)
    Q_PROPERTY(bool connected READ connected NOTIFY phoneChanged)
    Q_PROPERTY(QString phoneText READ phoneText NOTIFY phoneChanged)
    Q_PROPERTY(bool busy READ busy NOTIFY phoneChanged)

public:
    explicit Backend(const QString &webRoot, Phone *phone = nullptr, QObject *parent = nullptr);

    QString webUrl() const { return QStringLiteral("ot://app/index.html"); }
    QString webRoot() const { return m_webRoot; }
    bool connected() const;
    QString serial() const;
    bool busy() const;
    Jobs *jobs() const { return m_jobs; }
    QString phoneText() const;

    Q_INVOKABLE bool bridgeMessage(const QString &message);
    Q_INVOKABLE QString stateScript() const;
    Q_INVOKABLE void exportStats();
    Q_INVOKABLE void scanCards();

signals:
    void phoneChanged();
    void script(const QString &js);
    void notice(const QString &text);
    void languageRequested(const QString &language);

private:
    QString m_webRoot;
    void deliver(const QString &field, const QString &text, const QString &check);

    Phone *m_phone = nullptr;
    Jobs *m_jobs = nullptr;
};
