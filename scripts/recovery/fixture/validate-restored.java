import org.flywaydb.core.Flyway;

class ValidateRestored {
    public static void main(String[] args) {
        if (!args[0].matches("jdbc:mysql://127\\.0\\.0\\.1:13385/invite_recovery_[a-f0-9]{16}\\?serverTimezone=UTC")) {
            throw new IllegalArgumentException("Unexpected disposable Flyway target");
        }
        Flyway.configure().dataSource(args[0], "root", "")
                .locations("classpath:db/migration").cleanDisabled(true)
                .baselineOnMigrate(false).validateMigrationNaming(true)
                .ignoreMigrationPatterns(new String[0]).load().validate();
        System.out.println("PASS restored migration history validated against the application");
    }
}
