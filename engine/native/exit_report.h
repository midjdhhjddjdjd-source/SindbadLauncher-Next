/*
 * Sindbad Launcher Next - launch engine
 * Copyright (C) 2026 Sindbad Launcher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version. See the LICENSE file at the repository root.
 */

#ifndef SINDBAD_EXIT_REPORT_H
#define SINDBAD_EXIT_REPORT_H

#include <stdbool.h>

/**
 * Reports how the process ended and never returns.
 *
 * This is where the exit code and the signal flag come from. The engine decides what
 * a launch came to, but it can only be right if this reports the truth: a JVM that
 * exits 0 while the game never drew is the case the frame marker exists for, and a
 * process killed by a signal is not a clean exit even when the code looks small.
 */
_Noreturn void nominal_exit(int code, bool is_signal);

#endif
