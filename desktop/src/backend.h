#pragma once

#include <QObject>
#include <QString>

class Backend : public QObject {
    Q_OBJECT
    Q_PROPERTY(QString webUrl READ webUrl CONSTANT)
    Q_PROPERTY(QString webRoot READ webRoot CONSTANT)
    Q_PROPERTY(bool connected READ connected NOTIFY phoneChanged)
    Q_PROPERTY(QString phoneText READ phoneText NOTIFY phoneChanged)

public:
    explicit Backend(const QString &webRoot, QObject *parent = nullptr);

    QString webUrl() const { return QStringLiteral("ot://app/index.html"); }
    QString webRoot() const { return m_webRoot; }
    bool connected() const { return m_connected; }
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
    bool m_connected = false;
};
