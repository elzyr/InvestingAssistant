package pl.investassist.common;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.SmartTransactionObject;

public final class RecordingTransactionManager extends AbstractPlatformTransactionManager {

  public record TxEvent(int propagation, boolean readOnly, String outcome) {}

  private static final class TxObject {
    final int propagation;
    final boolean readOnly;
    boolean active = true;
    boolean rollbackOnly;

    TxObject(int propagation, boolean readOnly) {
      this.propagation = propagation;
      this.readOnly = readOnly;
    }
  }

  private static final class TxHandle implements SmartTransactionObject {
    TxObject tx;

    TxHandle(TxObject tx) {
      this.tx = tx;
    }

    @Override
    public boolean isRollbackOnly() {
      return tx != null && tx.rollbackOnly;
    }

    @Override
    public void flush() {}
  }

  private final ThreadLocal<Deque<TxObject>> stack = ThreadLocal.withInitial(ArrayDeque::new);
  public final List<TxEvent> events = new ArrayList<>();
  public RuntimeException failCommitWith;

  @Override
  protected Object doGetTransaction() {
    return new TxHandle(stack.get().peek());
  }

  @Override
  protected boolean isExistingTransaction(Object transaction) {
    TxHandle handle = (TxHandle) transaction;
    return handle.tx != null && handle.tx.active;
  }

  @Override
  protected void doBegin(Object transaction, TransactionDefinition definition) {
    TxObject tx = new TxObject(definition.getPropagationBehavior(), definition.isReadOnly());
    ((TxHandle) transaction).tx = tx;
    stack.get().push(tx);
  }

  @Override
  protected Object doSuspend(Object transaction) {
    return stack.get().pop();
  }

  @Override
  protected void doResume(Object transaction, Object suspendedResources) {
    stack.get().push((TxObject) suspendedResources);
  }

  @Override
  protected void doSetRollbackOnly(DefaultTransactionStatus status) {
    ((TxHandle) status.getTransaction()).tx.rollbackOnly = true;
  }

  @Override
  protected void doCommit(DefaultTransactionStatus status) {
    if (failCommitWith != null) {
      RuntimeException ex = failCommitWith;
      failCommitWith = null;
      throw ex;
    }
    TxObject tx = stack.get().pop();
    tx.active = false;
    events.add(new TxEvent(tx.propagation, tx.readOnly, "COMMIT"));
  }

  @Override
  protected void doRollback(DefaultTransactionStatus status) {
    TxObject tx = stack.get().pop();
    tx.active = false;
    events.add(new TxEvent(tx.propagation, tx.readOnly, "ROLLBACK"));
  }
}
