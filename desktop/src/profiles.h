#pragma once

#include <QObject>
#include <QString>
#include <QVariantList>

class Profiles : public QObject {
    Q_OBJECT
    Q_PROPERTY(QVariantList list READ list NOTIFY changed)
    Q_PROPERTY(QString current READ current NOTIFY changed)
    Q_PROPERTY(int currentIndex READ currentIndex NOTIFY changed)
    Q_PROPERTY(QString error READ error NOTIFY changed)

public:
    struct Entry {
        QString id;
        QString name;
        QString device;
        QString address;
    };

    explicit Profiles(const QString &dir, QObject *parent = nullptr);

    QVariantList list() const;
    QString current() const { return m_current; }
    int currentIndex() const;
    QString error() const { return m_error; }
    const QList<Entry> &entries() const { return m_entries; }

    Q_INVOKABLE QString add(const QString &name);
    Q_INVOKABLE bool select(const QString &id);
    Q_INVOKABLE bool rename(const QString &id, const QString &name);
    Q_INVOKABLE bool remove(const QString &id);
    bool setDevice(const QString &id, const QString &device);
    bool setAddress(const QString &id, const QString &address);

signals:
    void changed();

private:
    void load();
    bool save();
    int indexOf(const QString &id) const;

    QString m_file;
    QList<Entry> m_entries;
    QString m_current;
    QString m_error;
};
