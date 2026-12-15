/* Messages shared by the demo infusion-pump programs. */
#ifndef PUMP_PROTOCOL_H
#define PUMP_PROTOCOL_H

#include <stdint.h>
#include <sys/neutrino.h>

#define PUMP_NAME   "demo_pump"
#define ALARM_NAME  "demo_alarm"
#define MAX_RATE    500             /* ml per hour */

/* Private message types must be above _IO_MAX (0x1FF). */
enum { MSG_SET_RATE = 0x2000, MSG_GET_RATE, MSG_RAISE_ALARM };

/* Private pulse codes. */
enum { PULSE_ALARM_ACK = _PULSE_CODE_MINAVAIL };

typedef struct { uint16_t type; uint16_t pad; int32_t value; int32_t current; } request_t;
typedef struct { int32_t rate; } reply_t;

/* A channel can deliver a pulse or a message, so receive into both. */
typedef union { uint16_t type; struct _pulse pulse; request_t req; } inbox_t;

#endif
