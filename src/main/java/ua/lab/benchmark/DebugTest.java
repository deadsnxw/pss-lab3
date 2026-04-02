package ua.lab.benchmark;

import ua.lab.db.AccountDao;
import ua.lab.db.DatabaseSetup;
import javax.sql.DataSource;
import java.math.BigDecimal;

public class DebugTest {
    public static void main(String[] args) throws Exception {
        DataSource ds = DatabaseSetup.getDataSource();
        DatabaseSetup.seedAccounts(10);
        AccountDao dao = new AccountDao(ds);

        System.out.println("Balance before: " + dao.getTotalBalance());

        try {
            boolean result = dao.transferFunds(1, 2, BigDecimal.valueOf(100));
            System.out.println("Transfer result: " + result);
        } catch (AccountDao.OptimisticLockException e) {
            System.out.println("OptimisticLockException: " + e.getMessage());
        } catch (Exception e) {
            System.out.println("Other exception: " + e.getClass().getName() + ": " + e.getMessage());
        }

        System.out.println("Balance after:  " + dao.getTotalBalance());
        System.out.println("Account 1: " + dao.getBalance(1));
        System.out.println("Account 2: " + dao.getBalance(2));
    }
}