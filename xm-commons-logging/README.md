## xm-commons-logging
XM^online commons project for logging.

### Safe logging guard

Every application with `xm-commons-logging` on the classpath gets the guard; nothing has to be configured, and
no logback configuration (`logback-spring.xml`, `LOGGING_CONFIG`, `logging.config`) can turn it off.

`XmSafeLoggingConfigurator` is registered as a logback `Configurator` service, so logback runs it before it reads
any configuration file. It installs `XmSafeLoggingGuard`, which acts each time a configuration ends (including
the one Spring Boot applies and a rescan of a changed file) and when the logger context starts:

- CWE-117: every appender attached to a logger is wrapped into `XmSafeAppenderWrapper`, which passes the appender
  the event with each run of line breaks replaced by a space in the message, the arguments, the MDC keys and values,
  the key-value pairs and the exception messages. Each wrapped appender is logged at INFO:
  `Wrapped appender [CONSOLE] (ch.qos.logback.core.ConsoleAppender) of logger [ROOT] into XmSafeAppenderWrapper`.
- CVE-2026-19880: a `SiftingAppender` is removed wherever it is attached (also inside an `AsyncAppender`), stopped,
  logged at ERROR and reported as a logback configuration error, so Spring Boot does not start with it.

`logger.getAppender(name)` returns the wrapper; code that looks for a concrete appender type takes
`XmSafeAppenderWrapper.getDelegate()`.

Not covered: an appender attached in code after the configuration (for example the logstash appender of
`LogstashConfigurer`, whose JSON escapes line breaks), Spring Boot's built-in default configuration used when the
application has no logback configuration file, and Spring AOT-generated logging configuration.
