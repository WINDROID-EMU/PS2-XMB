// SPDX-FileCopyrightText: 2002-2026 PCSX2 Dev Team
// SPDX-License-Identifier: GPL-3.0+

#include "XmbTheme.h"

#include "pcsx2/Config.h"
#include "pcsx2/Host.h"

#include "common/HostSys.h"
#include "common/Path.h"

#include <QtCore/QDir>
#include <QtCore/QFileInfo>
#include <QtGui/QFont>
#include <QtGui/QFontDatabase>
#include <QtGui/QPalette>
#include <QtGui/QStyleHints>
#include <QtWidgets/QApplication>
#include <QtWidgets/QStyleFactory>

namespace XmbTheme
{
	static int s_regular_font_id = -1;

	static QString MakePath(const QString& dir, const char* relative)
	{
		return dir + QLatin1Char('/') + QString::fromUtf8(relative);
	}

	QString GetThemeDirectory()
	{
		QStringList candidates;
		const std::string configured = Host::GetBaseStringSettingValue("UI", "XmbThemePath", "");
		if (!configured.empty())
			candidates.push_back(QString::fromStdString(configured));

		candidates.push_back(QString::fromStdString(Path::Combine(EmuFolders::DataRoot, "xmb-theme")));
		candidates.push_back(QString::fromStdString(Path::Combine(EmuFolders::AppRoot, "resources/xmb-theme")));
		candidates.push_back(QDir::homePath() + QStringLiteral("/roms/themes/es-theme-xmb-fcamod"));
		candidates.push_back(QDir::homePath() + QStringLiteral("/.emulationstation/themes/es-theme-xmb-fcamod"));

		for (const QString& candidate : candidates)
		{
			const QDir dir(candidate);
			if (dir.exists(QStringLiteral("theme.xml")) && dir.exists(QStringLiteral("_inc")))
				return dir.absolutePath();
		}

		return QString();
	}

	bool IsAvailable()
	{
		return !GetThemeDirectory().isEmpty();
	}

	bool IsActive()
	{
		return Host::GetBaseStringSettingValue("UI", "Theme", "") == "xmb" && IsAvailable();
	}

	QIcon GetMenuIcon(const QString& name)
	{
		const QString dir = GetThemeDirectory();
		if (dir.isEmpty())
			return QIcon();

		return QIcon(MakePath(dir, "_inc/icons/psp-style/menu") + QLatin1Char('/') + name + QStringLiteral(".png"));
	}

	QPixmap GetLinePixmap()
	{
		const QString dir = GetThemeDirectory();
		if (dir.isEmpty())
			return QPixmap();

		return QPixmap(MakePath(dir, "_inc/icons/psp-style/line.png"));
	}

	QString GetWallpaperPath()
	{
		const QString dir = GetThemeDirectory();
		if (dir.isEmpty())
			return QString();

		const QString path = MakePath(dir, "_inc/background/bg_1.png");
		return QFileInfo::exists(path) ? path : QString();
	}

	QString GetFontPath(bool bold)
	{
		const QString dir = GetThemeDirectory();
		if (dir.isEmpty())
			return QString();

		QString name = bold ? QStringLiteral("FOT-NewRodin Pro B.otf") : QStringLiteral("FOT-NewRodin Pro DB.otf");
		const QString path = MakePath(dir, "_inc/fonts") + QLatin1Char('/') + name;
		return QFileInfo::exists(path) ? path : QString();
	}

	QString GetSoundPath(const QString& name)
	{
		const QString dir = GetThemeDirectory();
		if (dir.isEmpty())
			return QString();

		const QString path = MakePath(dir, "_inc/sounds") + QLatin1Char('/') + name;
		return QFileInfo::exists(path) ? path : QString();
	}

	void PlaySound(const QString& name)
	{
		const QString path = GetSoundPath(name);
		if (!path.isEmpty())
			Common::PlaySoundAsync(path.toUtf8().constData());
	}

	void PlayScrollSound() { PlaySound(QStringLiteral("scroll.wav")); }
	void PlaySelectSound() { PlaySound(QStringLiteral("select.wav")); }
	void PlayBackSound() { PlaySound(QStringLiteral("back.wav")); }

	static QString MakeStyleSheet()
	{
		return QStringLiteral(R"(
QMenuBar { background: transparent; color: #ffffff; }
QMenuBar::item { background: transparent; padding: 4px 10px; }
QMenuBar::item:selected { background: rgba(255, 255, 255, 32); }
QMenuBar::item:pressed { background: rgba(255, 255, 255, 48); }

QToolBar#xmbToolBar { background: transparent; border: none; spacing: 0px; padding: 0px; }
QWidget#xmbBar { background: transparent; }
QToolBar#xmbToolBar QToolButton { background: transparent; border: none; border-bottom: 2px solid transparent;
	color: rgba(255, 255, 255, 185); padding: 3px 20px 3px 20px; font-size: 14px; }
QToolBar#xmbToolBar QToolButton:hover, QToolBar#xmbToolBar QToolButton:focus, QToolBar#xmbToolBar QToolButton:pressed {
	color: #ffffff; border-bottom: 2px solid rgba(255, 255, 255, 200); }
QLabel#xmbClock { color: rgba(255, 255, 255, 200); font-size: 19px; padding-right: 12px; }

QWidget#GameListWidget { background: transparent; }
QStackedWidget#mainContainer { background: transparent; }
QWidget#GameListWidget QStackedWidget { background: transparent; }
QWidget#GameListWidget QTableView, QWidget#GameListWidget QListView {
	background-color: rgba(3, 8, 28, 140); color: #ffffff;
	selection-background-color: rgba(255, 255, 255, 36); selection-color: #ffffff;
	alternate-background-color: rgba(0, 0, 0, 40); border: none; outline: none; }
QWidget#GameListWidget QTableView QTableCornerButton::section { background-color: rgba(3, 8, 28, 210); border: none; }
QWidget#GameListWidget QTableView::item { padding: 6px 4px; }
QWidget#GameListWidget QHeaderView::section { background-color: rgba(3, 8, 28, 210); color: rgba(255, 255, 255, 190);
	border: none; border-bottom: 1px solid rgba(255, 255, 255, 36); padding: 4px; }
QWidget#GameListWidget QScrollBar:vertical { background: transparent; width: 10px; margin: 0px; }
QWidget#GameListWidget QScrollBar::handle:vertical { background: rgba(255, 255, 255, 70); min-height: 30px; border-radius: 5px; }
QWidget#GameListWidget QScrollBar::add-line:vertical, QWidget#GameListWidget QScrollBar::sub-line:vertical { height: 0px; }
QWidget#GameListWidget QScrollBar::add-page:vertical, QWidget#GameListWidget QScrollBar::sub-page:vertical { background: transparent; }
QWidget#GameListWidget QComboBox, QWidget#GameListWidget QLineEdit { background-color: rgba(3, 8, 28, 180);
	color: #ffffff; border: 1px solid rgba(255, 255, 255, 40); border-radius: 3px; padding: 2px 6px; }
QWidget#GameListWidget QPushButton { background-color: rgba(255, 255, 255, 26); color: #ffffff;
	border: 1px solid rgba(255, 255, 255, 70); border-radius: 12px; padding: 5px 16px; }
QWidget#GameListWidget QPushButton:hover { background-color: rgba(255, 255, 255, 50); }
QWidget#GameListWidget QPushButton:pressed { background-color: rgba(255, 255, 255, 80); }
QWidget#EmptyGameListWidget QLabel { color: #ffffff; }

QStatusBar { background: rgba(0, 0, 0, 70); color: rgba(255, 255, 255, 170); }
QStatusBar::item { border: none; }

QMenu { background-color: #0b1230ee; color: rgba(255, 255, 255, 210); border: 1px solid rgba(255, 255, 255, 36); }
QMenu::item { padding: 5px 28px 5px 24px; }
QMenu::item:selected { background-color: rgba(255, 255, 255, 36); color: #ffffff; }
QMenu::separator { height: 1px; background: rgba(255, 255, 255, 26); margin: 4px 8px; }

QToolTip { background-color: #0b1230f0; color: #ffffff; border: 1px solid rgba(255, 255, 255, 48); }
)");
	}

	void ApplyApplicationStyle(const QString& theme_dir)
	{
		qApp->setStyle(QStyleFactory::create("Fusion"));

		const QColor window(10, 16, 48);
		const QColor base(5, 9, 24);
		const QColor alternate(13, 21, 51);
		const QColor button(20, 28, 58);
		const QColor highlight(43, 63, 143);
		const QColor gray(128, 128, 128);

		QPalette palette;
		palette.setColor(QPalette::Window, window);
		palette.setColor(QPalette::WindowText, Qt::white);
		palette.setColor(QPalette::Base, base);
		palette.setColor(QPalette::AlternateBase, alternate);
		palette.setColor(QPalette::ToolTipBase, base);
		palette.setColor(QPalette::ToolTipText, Qt::white);
		palette.setColor(QPalette::Text, Qt::white);
		palette.setColor(QPalette::Button, button);
		palette.setColor(QPalette::ButtonText, Qt::white);
		palette.setColor(QPalette::Link, QColor(198, 238, 255));
		palette.setColor(QPalette::Highlight, highlight);
		palette.setColor(QPalette::HighlightedText, Qt::white);
		palette.setColor(QPalette::PlaceholderText, QColor(Qt::white).darker());

		palette.setColor(QPalette::Active, QPalette::Button, button);
		palette.setColor(QPalette::Disabled, QPalette::ButtonText, gray);
		palette.setColor(QPalette::Disabled, QPalette::WindowText, gray);
		palette.setColor(QPalette::Disabled, QPalette::Text, gray);
		palette.setColor(QPalette::Disabled, QPalette::Light, window);

		qApp->setPalette(palette);

		// Register the XMB font (FOT-NewRodin Pro) when the theme provides it.
		if (!theme_dir.isEmpty() && s_regular_font_id < 0)
		{
			const QString font_path = GetFontPath(false);
			if (!font_path.isEmpty())
			{
				s_regular_font_id = QFontDatabase::addApplicationFont(font_path);
				if (s_regular_font_id >= 0)
				{
					const QStringList families = QFontDatabase::applicationFontFamilies(s_regular_font_id);
					if (!families.isEmpty())
						qApp->setFont(QFont(families.first(), 10));
				}
			}
		}
		else if (!theme_dir.isEmpty() && s_regular_font_id >= 0)
		{
			const QStringList families = QFontDatabase::applicationFontFamilies(s_regular_font_id);
			if (!families.isEmpty())
				qApp->setFont(QFont(families.first(), 10));
		}

		qApp->setStyleSheet(MakeStyleSheet());
		qApp->styleHints()->setColorScheme(Qt::ColorScheme::Dark);
	}
} // namespace XmbTheme
