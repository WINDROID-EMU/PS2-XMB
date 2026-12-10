// SPDX-FileCopyrightText: 2002-2026 PCSX2 Dev Team
// SPDX-License-Identifier: GPL-3.0+

#pragma once

#include <QtCore/QString>
#include <QtGui/QIcon>
#include <QtGui/QPixmap>

/// XMB interface theme.
///
/// The visual assets (fonts, sounds, wallpaper, icons) come from the
/// es-theme-xmb-fcamod EmulationStation theme, which is CC BY-NC-SA 4.0 and
/// ships a proprietary FOT-NewRodin font. They are therefore deliberately not
/// part of the source tree: the theme is loaded from a user-provided directory
/// (see GetThemeDirectory) and the interface falls back to plain dark colours
/// when it is not present.
namespace XmbTheme
{
	/// Returns the directory holding theme.xml and _inc, or an empty string.
	/// Search order: UI/XmbThemePath, <data>/xmb-theme, <app>/resources/xmb-theme,
	/// ~/roms/themes/es-theme-xmb-fcamod and ~/.emulationstation/themes/...
	QString GetThemeDirectory();

	/// True when the theme selected in settings is "xmb" and its assets were found.
	bool IsActive();

	/// True when the selected theme directory holds the expected asset layout.
	bool IsAvailable();

	QIcon GetMenuIcon(const QString& name);
	QPixmap GetLinePixmap();

	QString GetWallpaperPath();
	QString GetFontPath(bool bold);
	QString GetSoundPath(const QString& name);

	void PlaySound(const QString& name);
	void PlayScrollSound();
	void PlaySelectSound();
	void PlayBackSound();

	/// Applies the XMB palette, font and stylesheet to the application.
	/// Safe to call with an empty theme directory (colours only).
	void ApplyApplicationStyle(const QString& theme_dir);
} // namespace XmbTheme
